package dev.turboism.plugin.acp.ui.session;

import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javax.swing.DefaultListModel;
import javax.swing.JList;
import javax.swing.SwingUtilities;

/** Session sidebar list with animated selection pill, swipe-left delete, and context menu. */
public final class AcpAnimatedSessionList extends JList<AcpSessionItem> {
    private static final int SESSION_ROW_GAP = 3;
    private static final int PILL_CORNER_ARC = AcpThemeControls.BUTTON_CORNER_ARC;
    private static final int SWIPE_START_SLOP_PX = 10;
    private static final int SWIPE_REVEAL_THRESHOLD_PX = 42;
    private static final int SWIPE_REVEAL_OFFSET_PX = 80;
    private static final int SWIPE_MAX_OFFSET_PX = 96;
    private static final int SWIPE_SNAPBACK_MS = 180;
    private static final int DELETE_EXIT_MS = 190;
    private static final int DELETE_EXIT_MIN_PX = 160;
    private static final int DELETE_PILL_MIN_WIDTH_PX = 4;
    private static final int DELETE_LABEL_PADDING_PX = 12;
    private static final float DELETE_LABEL_MIN_FONT_SIZE = 14F;
    private static final float DELETE_LABEL_FONT_DELTA = 1.5F;
    private static final float OPAQUE_ALPHA_THRESHOLD = 0.999F;
    private static final double LABEL_FADE_GAIN = 1.4;
    private static final String DEFAULT_DELETE_LABEL = "Delete";
    private static final Color DELETE_PILL_ARMED = new Color(0xD9, 0x3E, 0x3E);
    private static final Color DELETE_PILL_IDLE = new Color(0xB3, 0x4B, 0x4B);

    private final transient AcpMotion.Track pillY = new AcpMotion.Track(-1.0);
    private final transient AcpMotion.Track pillHeight = new AcpMotion.Track(0.0);
    private final transient AcpMotion.Track swipeTrack = new AcpMotion.Track(0.0);
    private final transient AcpMotion.Track deleteAlpha = new AcpMotion.Track(1.0);
    private transient boolean pillInitialized;
    private transient String deleteShortLabel = DEFAULT_DELETE_LABEL;
    private transient BooleanSupplier canDelete = () -> false;
    private transient Consumer<AcpSessionItem> onSwipeDeleteRequest = ignored -> {};
    private transient Consumer<String> onSwipeDelete = ignored -> {};
    private transient BiConsumer<MouseEvent, AcpSessionItem> onContextMenu = (ignoredEvent, ignoredItem) -> {};
    private transient IntConsumer restoreSelection = ignored -> {};
    private transient int swipeIndex = -1;
    private transient int lastCommittedSelection = -1;
    private transient int previousSelection = -1;
    private transient int swipePressX;
    private transient int swipePressY;
    private transient double swipeDragOriginOffset;
    private transient boolean swipeActive;
    private transient boolean swipeRevealed;
    private transient boolean pressedOnDeletePill;
    private transient boolean deletingTransition;
    private transient boolean suppressSelection;

    /**
     * Creates an animated session list backed by the given list model.
     *
     * @param model session list model
     */
    public AcpAnimatedSessionList(final DefaultListModel<AcpSessionItem> model) {
        super(model);
        setOpaque(false);
        addListSelectionListener(event -> {
            if (event.getValueIsAdjusting()) return;
            if (!suppressSelection) lastCommittedSelection = getSelectedIndex();
            syncSelectionPill(true);
        });
        final MouseAdapter interaction = new MouseAdapter() {
            @Override
            public void mouseMoved(final MouseEvent event) {
                if (swipeRevealed && swipeIndex >= 0 && isPointOnDeletePill(swipeIndex, event.getPoint())) {
                    setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                } else {
                    setCursor(Cursor.getDefaultCursor());
                }
            }

            @Override
            public void mouseExited(final MouseEvent event) {
                setCursor(Cursor.getDefaultCursor());
            }

            @Override
            public void mousePressed(final MouseEvent event) {
                if (deletingTransition) return;
                if (handlePopup(event)) return;
                if (!SwingUtilities.isLeftMouseButton(event) || !canDelete.getAsBoolean()) {
                    resetSwipeImmediate();
                    return;
                }
                final int index = rowAtPoint(event.getPoint());
                if (index < 0) {
                    if (swipeRevealed) animateSwipeSnapBack();
                    else resetSwipeImmediate();
                    return;
                }
                final boolean sameRevealedRow = swipeRevealed && index == swipeIndex;
                if (swipeRevealed && !sameRevealedRow) {
                    resetSwipeImmediate();
                }
                swipeTrack.stop();
                deleteAlpha.snapTo(1.0);
                swipeIndex = index;
                previousSelection = lastCommittedSelection;
                swipePressX = event.getX();
                swipePressY = event.getY();
                swipeActive = false;
                if (sameRevealedRow) {
                    swipeDragOriginOffset = swipeTrack.value();
                    pressedOnDeletePill = isPointOnDeletePill(index, event.getPoint());
                    suppressSelection = true;
                } else {
                    swipeTrack.snapTo(0.0);
                    swipeDragOriginOffset = 0.0;
                    pressedOnDeletePill = false;
                }
            }

            @Override
            public void mouseDragged(final MouseEvent event) {
                if (deletingTransition
                        || swipeIndex < 0
                        || !SwingUtilities.isLeftMouseButton(event)
                        || !canDelete.getAsBoolean()) {
                    return;
                }
                final int dx = event.getX() - swipePressX;
                final int dy = Math.abs(event.getY() - swipePressY);
                if (!swipeActive) {
                    final boolean horizontalSwipe = swipeRevealed
                            ? Math.abs(dx) > SWIPE_START_SLOP_PX && Math.abs(dx) > dy
                            : dx < -SWIPE_START_SLOP_PX && Math.abs(dx) > dy;
                    if (horizontalSwipe) {
                        swipeActive = true;
                        pressedOnDeletePill = false;
                        suppressSelection = true;
                    } else {
                        return;
                    }
                }
                final int maxOffset = maxSwipeOffset();
                final int clamped = (int) Math.round(Math.max(-maxOffset, Math.min(0.0, swipeDragOriginOffset + dx)));
                if (clamped != (int) Math.round(swipeTrack.value())) {
                    swipeTrack.snapTo(clamped);
                    repaint();
                }
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                if (deletingTransition) return;
                if (handlePopup(event)) {
                    resetSwipeImmediate();
                    return;
                }
                if (swipeIndex < 0) {
                    resetSwipeImmediate();
                    return;
                }
                final int targetIndex = swipeIndex;
                final int restoreIndex = previousSelection;
                final AcpSessionItem target =
                        targetIndex < getModel().getSize() ? getModel().getElementAt(targetIndex) : null;
                if (!swipeActive) {
                    if (swipeRevealed) {
                        final boolean confirmDelete =
                                pressedOnDeletePill && isPointOnDeletePill(targetIndex, event.getPoint());
                        pressedOnDeletePill = false;
                        if (restoreIndex != getSelectedIndex()) {
                            restoreSelection.accept(restoreIndex);
                        }
                        if (confirmDelete && target != null) {
                            onSwipeDeleteRequest.accept(target);
                        } else {
                            animateSwipeSnapBack();
                        }
                        return;
                    }
                    resetSwipeImmediate();
                    return;
                }
                pressedOnDeletePill = false;
                if (restoreIndex != getSelectedIndex()) {
                    restoreSelection.accept(restoreIndex);
                }
                if (swipeTrack.value() <= -SWIPE_REVEAL_THRESHOLD_PX && target != null) {
                    animateSwipeReveal();
                } else {
                    animateSwipeSnapBack();
                }
            }
        };
        addMouseListener(interaction);
        addMouseMotionListener(interaction);
    }

    /**
     * Configures swipe-to-delete and context menu interaction callbacks.
     *
     * @param deleteLabel localized delete pill label
     * @param deletable supplier reporting whether deletion is currently allowed
     * @param swipeDeleteRequestAction callback requesting confirmation for a swiped row
     * @param swipeDeleteAction callback executing deletion after exit animation
     * @param contextMenuAction callback opening the row context menu
     * @param restoreSelectionAction callback restoring selection after a swipe gesture
     */
    public void configureDeleteInteractions(
            final String deleteLabel,
            final BooleanSupplier deletable,
            final Consumer<AcpSessionItem> swipeDeleteRequestAction,
            final Consumer<String> swipeDeleteAction,
            final BiConsumer<MouseEvent, AcpSessionItem> contextMenuAction,
            final IntConsumer restoreSelectionAction) {
        deleteShortLabel = Objects.requireNonNullElse(deleteLabel, DEFAULT_DELETE_LABEL);
        canDelete = Objects.requireNonNull(deletable, "deletable");
        onSwipeDeleteRequest = Objects.requireNonNull(swipeDeleteRequestAction, "swipeDeleteRequestAction");
        onSwipeDelete = Objects.requireNonNull(swipeDeleteAction, "swipeDeleteAction");
        onContextMenu = Objects.requireNonNull(contextMenuAction, "contextMenuAction");
        restoreSelection = Objects.requireNonNull(restoreSelectionAction, "restoreSelectionAction");
    }

    /**
     * Plays the slide-and-fade delete transition for a confirmed session deletion.
     *
     * @param sessionId identifier of the session being deleted
     */
    public void animateDeleteSession(final String sessionId) {
        if (deletingTransition || sessionId == null || sessionId.isBlank() || !canDelete.getAsBoolean()) return;
        for (int index = 0; index < getModel().getSize(); index++) {
            if (sessionId.equals(getModel().getElementAt(index).sessionId())) {
                final boolean alreadyRevealed = swipeRevealed && swipeIndex == index;
                swipeIndex = index;
                swipeActive = true;
                if (!alreadyRevealed) swipeTrack.snapTo(0.0);
                animateDeleteRow(index, sessionId);
                return;
            }
        }
        onSwipeDelete.accept(sessionId);
    }

    /**
     * Returns whether a row is currently held open in swipe-revealed state.
     *
     * @return {@code true} when a delete pill is revealed
     */
    public boolean isSwipeRevealed() {
        return swipeRevealed;
    }

    /**
     * Consumes and clears the transient selection-suppression flag set during swipe gestures.
     *
     * @return {@code true} if selection suppression was active
     */
    public boolean consumeSuppressedSelection() {
        if (!suppressSelection) return false;
        suppressSelection = false;
        return true;
    }

    /**
     * Returns the current horizontal swipe offset in pixels for a row.
     *
     * @param index row index
     * @return horizontal offset in pixels, or zero when idle
     */
    public int swipeOffsetForRow(final int index) {
        return (swipeActive || swipeRevealed || deletingTransition) && index == swipeIndex
                ? (int) Math.round(swipeTrack.value())
                : 0;
    }

    /**
     * Returns the current paint opacity for a row.
     *
     * @param index row index
     * @return alpha value in {@code [0.0, 1.0]}
     */
    public float alphaForRow(final int index) {
        return deletingTransition && index == swipeIndex ? (float) deleteAlpha.value() : 1.0F;
    }

    private Rectangle deletePillBounds(final int index) {
        if (index < 0 || index >= getModel().getSize()) return null;
        final Rectangle bounds = getCellBounds(index, index);
        if (bounds == null || bounds.height <= SESSION_ROW_GAP * 2) return null;
        final int revealWidth = Math.min(bounds.width, (int) Math.round(-swipeTrack.value()));
        if (revealWidth <= DELETE_PILL_MIN_WIDTH_PX) return null;
        final Insets insets = getInsets();
        final int x = getWidth() - insets.right - revealWidth;
        final int y = bounds.y + SESSION_ROW_GAP;
        final int height = bounds.height - SESSION_ROW_GAP * 2;
        return new Rectangle(x, y, revealWidth, height);
    }

    private int maxSwipeOffset() {
        final Insets insets = getInsets();
        return Math.max(SWIPE_MAX_OFFSET_PX, Math.max(0, getWidth() - insets.left - insets.right));
    }

    private boolean isPointOnDeletePill(final int index, final Point point) {
        final Rectangle pill = deletePillBounds(index);
        return pill != null && pill.contains(point);
    }

    private void animateSwipeReveal() {
        swipeActive = false;
        swipeRevealed = true;
        if (AcpMotion.isReduceMotion()) {
            swipeTrack.snapTo(-SWIPE_REVEAL_OFFSET_PX);
            repaint();
            return;
        }
        swipeTrack.animateTo(
                -SWIPE_REVEAL_OFFSET_PX, SWIPE_SNAPBACK_MS, AcpMotion.EMPHASIZED, this::repaint, this::repaint);
    }

    /** Animates any revealed swipe row back to its resting position. */
    public void animateSwipeSnapBack() {
        swipeActive = false;
        swipeRevealed = false;
        if (AcpMotion.isReduceMotion()) {
            resetSwipeImmediate();
            return;
        }
        swipeTrack.animateTo(0.0, SWIPE_SNAPBACK_MS, AcpMotion.EMPHASIZED, this::repaint, this::resetSwipeImmediate);
    }

    private void animateDeleteRow(final int index, final String sessionId) {
        if (AcpMotion.isReduceMotion()) {
            resetSwipeImmediate();
            onSwipeDelete.accept(sessionId);
            return;
        }
        deletingTransition = true;
        swipeIndex = index;
        swipeActive = true;
        swipeRevealed = false;
        deleteAlpha.snapTo(1.0);
        final double exitTarget = -Math.max(SWIPE_MAX_OFFSET_PX, Math.max(DELETE_EXIT_MIN_PX, getWidth()));
        swipeTrack.animateTo(exitTarget, DELETE_EXIT_MS, AcpMotion.EMPHASIZED, this::repaint, () -> {});
        deleteAlpha.animateTo(0.0, DELETE_EXIT_MS, AcpMotion.EMPHASIZED, this::repaint, () -> {
            resetSwipeImmediate();
            onSwipeDelete.accept(sessionId);
        });
    }

    private boolean handlePopup(final MouseEvent event) {
        if (!event.isPopupTrigger()) return false;
        final int index = rowAtPoint(event.getPoint());
        if (index < 0 || index >= getModel().getSize()) return true;
        onContextMenu.accept(event, getModel().getElementAt(index));
        return true;
    }

    private int rowAtPoint(final Point point) {
        final int index = locationToIndex(point);
        if (index < 0) return -1;
        final Rectangle bounds = getCellBounds(index, index);
        return bounds != null && bounds.contains(point) ? index : -1;
    }

    /** Resets all swipe state and offsets immediately without animation. */
    public void resetSwipeImmediate() {
        final boolean dirty =
                swipeActive || swipeRevealed || deletingTransition || swipeTrack.value() != 0.0 || swipeIndex >= 0;
        swipeTrack.stop();
        deleteAlpha.stop();
        swipeTrack.snapTo(0.0);
        deleteAlpha.snapTo(1.0);
        swipeIndex = -1;
        previousSelection = -1;
        swipeDragOriginOffset = 0.0;
        swipeActive = false;
        swipeRevealed = false;
        pressedOnDeletePill = false;
        deletingTransition = false;
        setCursor(Cursor.getDefaultCursor());
        if (dirty) repaint();
    }

    /** Stops all active selection pill and swipe animations. */
    public void stopAnimations() {
        pillY.stop();
        pillHeight.stop();
        swipeTrack.stop();
        deleteAlpha.stop();
    }

    private void syncSelectionPill(final boolean animate) {
        final int index = getSelectedIndex();
        if (index < 0) {
            pillInitialized = false;
            pillY.stop();
            pillHeight.stop();
            repaint();
            return;
        }
        final Rectangle bounds = getCellBounds(index, index);
        if (bounds == null || bounds.height <= 0) {
            pillInitialized = false;
            return;
        }
        if (!animate || !pillInitialized || AcpMotion.isReduceMotion()) {
            pillY.snapTo(bounds.y);
            pillHeight.snapTo(bounds.height);
            pillInitialized = true;
            repaint();
            return;
        }
        final int durationMs =
                AcpMotion.effectiveDurationMs(AcpMotion.SESSION_PILL_MS, AcpMotion.SESSION_PILL_KEYBOARD_MS);
        pillY.animateTo(bounds.y, durationMs, AcpMotion.EMPHASIZED, this::repaint, this::repaint);
        pillHeight.animateTo(bounds.height, durationMs, AcpMotion.EMPHASIZED, this::repaint, this::repaint);
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setColor(getBackground());
            g.fillRect(0, 0, getWidth(), getHeight());
            final int selected = getSelectedIndex();
            if (selected >= 0) {
                final Rectangle bounds = getCellBounds(selected, selected);
                if (bounds != null && bounds.height > 0) {
                    if (!pillInitialized || (!pillY.isRunning() && !pillHeight.isRunning())) {
                        pillY.snapTo(bounds.y);
                        pillHeight.snapTo(bounds.height);
                        pillInitialized = true;
                    }
                    final Insets insets = getInsets();
                    final int width = getWidth() - insets.left - insets.right;
                    final int y = (int) Math.round(pillY.value());
                    final int height = (int) Math.round(pillHeight.value());
                    if (width > 0 && height > 2) {
                        paintSelectedSessionCard(
                                g, insets.left, y + SESSION_ROW_GAP, width, height - SESSION_ROW_GAP * 2);
                    }
                }
            }
            paintSwipeDeleteBackdrop(g);
        } finally {
            g.dispose();
        }
        super.paintComponent(graphics);
    }

    private void paintSelectedSessionCard(
            final Graphics2D g, final int x, final int y, final int width, final int height) {
        if (width <= 0 || height <= 2) return;
        final int topHeight = height / 2;
        final Color accent = getSelectionBackground();
        final Color lowerBackground = AcpChatTheme.paper();
        final Shape cardShape = new RoundRectangle2D.Float(x, y, width, height, PILL_CORNER_ARC, PILL_CORNER_ARC);
        final Shape previousClip = g.getClip();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.clip(cardShape);
        g.setColor(accent);
        g.fillRect(x, y, width, topHeight);
        g.setColor(lowerBackground);
        g.fillRect(x, y + topHeight, width, height - topHeight);
        g.setClip(previousClip);
        g.setColor(accent);
        g.drawRoundRect(x, y, width - 1, height - 1, PILL_CORNER_ARC, PILL_CORNER_ARC);
    }

    private void paintSwipeDeleteBackdrop(final Graphics2D g) {
        final double offset = swipeTrack.value();
        if ((!swipeActive && !swipeRevealed && !deletingTransition) || swipeIndex < 0 || offset >= 0.0) return;
        final Rectangle pill = deletePillBounds(swipeIndex);
        if (pill == null) return;
        final int x = pill.x;
        final int y = pill.y;
        final int revealWidth = pill.width;
        final int height = pill.height;
        final double progress = Math.min(1.0, (-offset) / SWIPE_REVEAL_THRESHOLD_PX);
        final float backdropAlpha = deletingTransition ? (float) Math.max(0.0, deleteAlpha.value()) : 1.0F;
        final Composite originalComposite = g.getComposite();
        if (backdropAlpha < OPAQUE_ALPHA_THRESHOLD) {
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, backdropAlpha));
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(blendColor(DELETE_PILL_IDLE, DELETE_PILL_ARMED, progress));
        g.fillRoundRect(x, y, revealWidth, height, PILL_CORNER_ARC, PILL_CORNER_ARC);
        g.setFont(getFont()
                .deriveFont(
                        Font.BOLD,
                        Math.max(DELETE_LABEL_MIN_FONT_SIZE, getFont().getSize2D() + DELETE_LABEL_FONT_DELTA)));
        final FontMetrics metrics = g.getFontMetrics();
        if (revealWidth >= metrics.stringWidth(deleteShortLabel) + DELETE_LABEL_PADDING_PX) {
            final float labelAlpha = backdropAlpha * (float) Math.min(1.0, progress * LABEL_FADE_GAIN);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, labelAlpha));
            g.setColor(Color.WHITE);
            final int textX = x + (revealWidth - metrics.stringWidth(deleteShortLabel)) / 2;
            final int textY = y + (height - metrics.getHeight()) / 2 + metrics.getAscent();
            g.drawString(deleteShortLabel, textX, textY);
        }
        g.setComposite(originalComposite);
    }

    private static Color blendColor(final Color start, final Color end, final double fraction) {
        final double t = Math.max(0.0, Math.min(1.0, fraction));
        final int r = (int) Math.round(start.getRed() + (end.getRed() - start.getRed()) * t);
        final int g = (int) Math.round(start.getGreen() + (end.getGreen() - start.getGreen()) * t);
        final int b = (int) Math.round(start.getBlue() + (end.getBlue() - start.getBlue()) * t);
        return new Color(r, g, b);
    }
}

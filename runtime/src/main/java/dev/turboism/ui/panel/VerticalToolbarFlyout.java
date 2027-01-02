package dev.turboism.ui.panel;

import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.toolbar.RightDockPanel;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog.ModalityType;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;

/**
 * Modeless flyout host anchored beside a vertical-toolbar button.
 *
 * <p>In collapsed icon-strip mode, {@link SharedHost} allows multiple independent floating
 * {@link JDialog} windows to remain open simultaneously and be dragged by their headers.
 * In expanded dock mode, occupants mount sequentially inside the shared {@link RightDockPanel}.</p>
 */
final class VerticalToolbarFlyout {

    static final int DEFAULT_WIDTH = 340;
    static final int DEFAULT_HEIGHT = 320;
    static final Dimension DEFAULT_SIZE = new Dimension(DEFAULT_WIDTH, DEFAULT_HEIGHT);
    static final Dimension PALETTE_SIZE = new Dimension(360, 480);
    public static final String FLYOUT_WINDOW_PROPERTY = "turboism.verticalToolbar.flyoutWindow";
    static final String FLYOUT_HEADER_PROPERTY = "turboism.verticalToolbar.flyoutHeader";

    private static final String PLACEMENT_PREFIX = "vertical-toolbar:";
    private static final String PLACEMENT_SEPARATOR = ":";
    private static final int PLACEMENT_PARTS = 2;
    private static final int ANCHOR_GAP = 4;
    private static final int CONTENT_PADDING = 6;
    private static final int RESIZE_BORDER_PX = 6;
    private static final int RESIZE_NONE = 0;
    private static final int RESIZE_LEFT = 1;
    private static final int RESIZE_RIGHT = 2;
    private static final int RESIZE_TOP = 4;
    private static final int RESIZE_BOTTOM = 8;
    private static final int MIN_STACKED_HEIGHT = 180;
    private static final int STACK_TOP_RESERVE = 32;
    private static final int STACK_BOTTOM_RESERVE = 8;
    private static final int MAX_INITIAL_PLACEMENT_RESTORES = 4;
    private static final String BORDER_COLOR_KEY = "Separator.foreground";
    private static final String HOST_NAMES_TABLE = "optimization-model-host-names";
    private static final String COLOR_CHOOSER_OWNER = "colorChooserOwner";
    private static final String COLOR_CHOOSER_PREFIX =
            ReviewedResourceTable.baselineValue(HOST_NAMES_TABLE, COLOR_CHOOSER_OWNER)
                            .replace('/', '.') + "$";

    private final SharedHost host;
    private final Object token;

    VerticalToolbarFlyout(
            final SharedHost host,
            final FlyoutAnchor anchor,
            final String title,
            final JComponent content,
            final Dimension size,
            final Runnable onRelease) {
        this.host = Objects.requireNonNull(host, "host");
        this.token = host.show(anchor, title, content, size, onRelease);
    }

    static Optional<Target> target(final String placement) {
        if (!placement.startsWith(PLACEMENT_PREFIX)) {
            return Optional.empty();
        }
        final String[] parts =
                placement.substring(PLACEMENT_PREFIX.length()).split(PLACEMENT_SEPARATOR, PLACEMENT_PARTS);
        if (parts.length != PLACEMENT_PARTS || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalArgumentException("Vertical toolbar placement requires a toolbar and button ID");
        }
        return Optional.of(new Target(parts[0], parts[1]));
    }

    void show() {
        host.bringToFront(token);
    }

    void close() {
        host.close(token);
    }

    record Target(String toolbar, String button) {
        FlyoutAnchor requireAnchor(final String pluginId) {
            return VerifiedVerticalToolbarHostOperations.flyoutAnchor(pluginId, toolbar, button)
                    .orElseThrow(() -> new IllegalStateException("Vertical toolbar button is unavailable"));
        }
    }

    private record FloatingEntry(
            JDialog window,
            JPanel frameRoot,
            JComponent content,
            FlyoutAnchor anchor,
            String flyoutKey,
            Dimension preferredSize,
            Runnable onRelease,
            AtomicBoolean userPositioned,
            AtomicReference<Rectangle> expectedBounds) {}

    private record DockedEntry(Object token, JComponent content, Runnable onRelease, RightDockPanel dock) {}

    /**
     * Manages concurrent modeless floating flyouts in collapsed mode and per-group docked
     * occupants in expanded {@link RightDockPanel} mode.
     */
    static final class SharedHost {
        private final FlyoutBoundsStore boundsStore;
        private final Map<Object, FloatingEntry> floatingEntries = new LinkedHashMap<>();
        private final Map<String, DockedEntry> dockedByGroup = new LinkedHashMap<>();
        private final Set<RightDockPanel> trackedDocks = new LinkedHashSet<>();

        SharedHost() {
            this(FlyoutBoundsStore.defaultStore());
        }

        SharedHost(final FlyoutBoundsStore boundsStore) {
            this.boundsStore = Objects.requireNonNull(boundsStore, "boundsStore");
        }

        Object show(
                final FlyoutAnchor anchor,
                final String title,
                final JComponent content,
                final Dimension preferredSize,
                final Runnable onRelease) {
            Objects.requireNonNull(anchor, "anchor");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(content, "content");
            Objects.requireNonNull(preferredSize, "preferredSize");

            final JComponent button = anchor.component();
            final RightDockPanel dock = RightDockPanel.findFor(button).orElse(null);
            if (dock != null) {
                trackedDocks.add(dock);
                dock.setModeChangeHandler(expanded -> onDockModeChanged(dock, expanded));
                dock.setDismissFlyoutsHandler(() -> closeAllFloatingForDock(dock));
                dock.setGroupTransferHandler((fromGroup, toGroup) -> transferDockedGroup(dock, fromGroup, toGroup));
            }

            final Object token = new Object();
            if (dock != null && dock.isExpanded()) {
                final String groupId = dock.groupIdForAnchor(button);
                releaseDockedGroup(groupId);
                dockedByGroup.put(groupId, new DockedEntry(token, content, onRelease, dock));
                dock.markActiveAnchor(button);
                setFlyoutHeaderVisible(content, false);
                dock.mountContent(groupId, content);
                return token;
            }

            setFlyoutHeaderVisible(content, true);
            final Window owner = SwingUtilities.getWindowAncestor(button);
            final JDialog dialog = createDialog(owner, title);
            final JPanel frameRoot = new JPanel(new BorderLayout());
            applyBorder(frameRoot);
            frameRoot.add(content, BorderLayout.CENTER);
            final String flyoutKey = resolveFlyoutKey(anchor, title);
            final Optional<Rectangle> savedBounds = boundsStore.read(flyoutKey);
            final FloatingEntry entry = new FloatingEntry(
                    dialog,
                    frameRoot,
                    content,
                    anchor,
                    flyoutKey,
                    new Dimension(preferredSize),
                    onRelease,
                    new AtomicBoolean(savedBounds.isPresent()),
                    new AtomicReference<>());
            installHeaderDrag(content, entry, this::relayoutFloatingWindows, () -> persistBounds(entry));
            installEdgeResize(frameRoot, entry, this::relayoutFloatingWindows, () -> persistBounds(entry));
            dialog.setContentPane(frameRoot);

            floatingEntries.put(token, entry);
            if (savedBounds.isPresent()) {
                final Rectangle clamped = FlyoutBoundsStore.clampToVisibleScreen(savedBounds.get(), button);
                entry.expectedBounds().set(new Rectangle(clamped));
                dialog.setBounds(clamped);
                if (dock != null) {
                    relayoutFloatingWindows();
                }
            } else if (dock != null) {
                relayoutFloatingWindows();
            } else {
                final Dimension size = clampSize(button, preferredSize);
                final Rectangle placed = positionBesideAnchor(dialog, anchor, size, Integer.MIN_VALUE);
                entry.expectedBounds().set(new Rectangle(placed));
            }
            installInitialPlacementGuard(dialog, entry);
            frameRoot.revalidate();
            frameRoot.repaint();
            dialog.setVisible(true);
            dialog.toFront();
            return token;
        }

        private void persistBounds(final FloatingEntry entry) {
            boundsStore.write(entry.flyoutKey(), entry.window().getBounds());
        }

        private static String resolveFlyoutKey(final FlyoutAnchor anchor, final String title) {
            final String name = anchor.component().getName();
            if (name != null && !name.isBlank()) {
                return name;
            }
            return title;
        }

        private void closeAllFloatingForDock(final RightDockPanel dock) {
            final List<Object> tokensToRemove = new ArrayList<>();
            final List<FloatingEntry> entriesToClose = new ArrayList<>();
            for (final Map.Entry<Object, FloatingEntry> pair : floatingEntries.entrySet()) {
                final JComponent button = pair.getValue().anchor().component();
                if (RightDockPanel.findFor(button).orElse(null) == dock) {
                    tokensToRemove.add(pair.getKey());
                    entriesToClose.add(pair.getValue());
                }
            }
            if (entriesToClose.isEmpty()) {
                return;
            }
            for (final Object token : tokensToRemove) {
                floatingEntries.remove(token);
            }
            for (final FloatingEntry entry : entriesToClose) {
                disposeFloatingWithoutRelease(entry);
                if (entry.onRelease() != null) {
                    entry.onRelease().run();
                }
                dock.triggerTabForAnchor(entry.anchor().component());
            }
            dock.resetAllAnchorSpacers();
            dock.layoutIconStripNow();
        }

        private void onDockModeChanged(final RightDockPanel dock, final boolean expanded) {
            if (expanded) {
                dock.resetAllAnchorSpacers();
                dock.layoutIconStripNow();
                if (!floatingEntries.isEmpty()) {
                    // Promote the most recent floating window per group into its expanded group pane.
                    final Map<String, List<Map.Entry<Object, FloatingEntry>>> byGroup = new LinkedHashMap<>();
                    final List<Object> dockTokens = new ArrayList<>();
                    for (final Map.Entry<Object, FloatingEntry> pair : floatingEntries.entrySet()) {
                        final JComponent button = pair.getValue().anchor().component();
                        if (RightDockPanel.findFor(button).orElse(null) == dock) {
                            dockTokens.add(pair.getKey());
                            final String groupId = dock.groupIdForAnchor(button);
                            byGroup.computeIfAbsent(groupId, ignored -> new ArrayList<>())
                                    .add(pair);
                        }
                    }
                    for (final Object token : dockTokens) {
                        floatingEntries.remove(token);
                    }
                    for (final Map.Entry<String, List<Map.Entry<Object, FloatingEntry>>> groupPair :
                            byGroup.entrySet()) {
                        final String groupId = groupPair.getKey();
                        final List<Map.Entry<Object, FloatingEntry>> entries = groupPair.getValue();
                        final Map.Entry<Object, FloatingEntry> promoted = entries.get(entries.size() - 1);
                        for (int index = 0; index < entries.size() - 1; index++) {
                            final FloatingEntry other = entries.get(index).getValue();
                            disposeFloatingWithoutRelease(other);
                            if (other.onRelease() != null) {
                                other.onRelease().run();
                            }
                            dock.triggerTabForAnchor(other.anchor().component());
                        }
                        final FloatingEntry target = promoted.getValue();
                        target.frameRoot().remove(target.content());
                        target.window().setVisible(false);
                        target.window().dispose();

                        releaseDockedGroup(groupId);
                        dockedByGroup.put(
                                groupId,
                                new DockedEntry(promoted.getKey(), target.content(), target.onRelease(), dock));
                        dock.markActiveAnchor(target.anchor().component());
                        setFlyoutHeaderVisible(target.content(), false);
                        dock.mountContent(groupId, target.content());
                    }
                }
                return;
            }
            releaseDockedForDock(dock);
        }

        private static void setFlyoutHeaderVisible(final JComponent content, final boolean visible) {
            for (final Component child : content.getComponents()) {
                if (child instanceof JComponent swing
                        && Boolean.TRUE.equals(swing.getClientProperty(FLYOUT_HEADER_PROPERTY))) {
                    swing.setVisible(visible);
                }
            }
        }

        private static void installHeaderDrag(
                final JComponent content,
                final FloatingEntry entry,
                final Runnable onDetached,
                final Runnable onBoundsCommitted) {
            final JDialog dialog = entry.window();
            for (final Component child : content.getComponents()) {
                if (child instanceof JComponent swing
                        && Boolean.TRUE.equals(swing.getClientProperty(FLYOUT_HEADER_PROPERTY))) {
                    final MouseAdapter drag = new MouseAdapter() {
                        private Point dragOffset;
                        private boolean moved;

                        @Override
                        public void mousePressed(final MouseEvent event) {
                            entry.expectedBounds().set(null);
                            final Point screen = event.getLocationOnScreen();
                            final Point location = dialog.getLocation();
                            dragOffset = new Point(screen.x - location.x, screen.y - location.y);
                            moved = false;
                        }

                        @Override
                        public void mouseDragged(final MouseEvent event) {
                            if (dragOffset == null) {
                                return;
                            }
                            final Point screen = event.getLocationOnScreen();
                            dialog.setLocation(screen.x - dragOffset.x, screen.y - dragOffset.y);
                            moved = true;
                            if (entry.userPositioned().compareAndSet(false, true)) {
                                onDetached.run();
                            }
                        }

                        @Override
                        public void mouseReleased(final MouseEvent event) {
                            if (moved) {
                                moved = false;
                                onBoundsCommitted.run();
                            }
                            dragOffset = null;
                        }
                    };
                    swing.addMouseListener(drag);
                    swing.addMouseMotionListener(drag);
                }
            }
        }

        private static void installEdgeResize(
                final JPanel frameRoot,
                final FloatingEntry entry,
                final Runnable onDetached,
                final Runnable onBoundsCommitted) {
            final JDialog dialog = entry.window();
            final MouseAdapter resize = new MouseAdapter() {
                private int activeEdges = RESIZE_NONE;
                private Point startScreen;
                private Rectangle startBounds;
                private boolean resized;

                @Override
                public void mouseMoved(final MouseEvent event) {
                    final int edges = detectResizeEdges(frameRoot, event.getPoint());
                    frameRoot.setCursor(Cursor.getPredefinedCursor(cursorForEdges(edges)));
                }

                @Override
                public void mouseExited(final MouseEvent event) {
                    if (activeEdges == RESIZE_NONE) {
                        frameRoot.setCursor(Cursor.getDefaultCursor());
                    }
                }

                @Override
                public void mousePressed(final MouseEvent event) {
                    activeEdges = detectResizeEdges(frameRoot, event.getPoint());
                    if (activeEdges == RESIZE_NONE) {
                        return;
                    }
                    entry.expectedBounds().set(null);
                    startScreen = event.getLocationOnScreen();
                    startBounds = dialog.getBounds();
                    resized = false;
                }

                @Override
                public void mouseDragged(final MouseEvent event) {
                    if (activeEdges == RESIZE_NONE || startScreen == null || startBounds == null) {
                        return;
                    }
                    final Point screen = event.getLocationOnScreen();
                    final int dx = screen.x - startScreen.x;
                    final int dy = screen.y - startScreen.y;
                    int x = startBounds.x;
                    int y = startBounds.y;
                    int width = startBounds.width;
                    int height = startBounds.height;

                    if ((activeEdges & RESIZE_LEFT) != 0) {
                        final int newWidth = Math.max(FlyoutBoundsStore.MIN_WIDTH, startBounds.width - dx);
                        x = startBounds.x + (startBounds.width - newWidth);
                        width = newWidth;
                    } else if ((activeEdges & RESIZE_RIGHT) != 0) {
                        width = Math.max(FlyoutBoundsStore.MIN_WIDTH, startBounds.width + dx);
                    }
                    if ((activeEdges & RESIZE_TOP) != 0) {
                        final int newHeight = Math.max(FlyoutBoundsStore.MIN_HEIGHT, startBounds.height - dy);
                        y = startBounds.y + (startBounds.height - newHeight);
                        height = newHeight;
                    } else if ((activeEdges & RESIZE_BOTTOM) != 0) {
                        height = Math.max(FlyoutBoundsStore.MIN_HEIGHT, startBounds.height + dy);
                    }
                    dialog.setBounds(x, y, width, height);
                    dialog.validate();
                    resized = true;
                    if (entry.userPositioned().compareAndSet(false, true)) {
                        onDetached.run();
                    }
                }

                @Override
                public void mouseReleased(final MouseEvent event) {
                    if (resized) {
                        resized = false;
                        onBoundsCommitted.run();
                    }
                    activeEdges = RESIZE_NONE;
                    startScreen = null;
                    startBounds = null;
                    frameRoot.setCursor(Cursor.getDefaultCursor());
                }
            };
            frameRoot.addMouseListener(resize);
            frameRoot.addMouseMotionListener(resize);
        }

        private static int detectResizeEdges(final JPanel frameRoot, final Point point) {
            int edges = RESIZE_NONE;
            if (point.x <= RESIZE_BORDER_PX) {
                edges |= RESIZE_LEFT;
            } else if (point.x >= frameRoot.getWidth() - RESIZE_BORDER_PX) {
                edges |= RESIZE_RIGHT;
            }
            if (point.y <= RESIZE_BORDER_PX) {
                edges |= RESIZE_TOP;
            } else if (point.y >= frameRoot.getHeight() - RESIZE_BORDER_PX) {
                edges |= RESIZE_BOTTOM;
            }
            return edges;
        }

        private static int cursorForEdges(final int edges) {
            return switch (edges) {
                case RESIZE_LEFT -> Cursor.W_RESIZE_CURSOR;
                case RESIZE_RIGHT -> Cursor.E_RESIZE_CURSOR;
                case RESIZE_TOP -> Cursor.N_RESIZE_CURSOR;
                case RESIZE_BOTTOM -> Cursor.S_RESIZE_CURSOR;
                case RESIZE_LEFT | RESIZE_TOP -> Cursor.NW_RESIZE_CURSOR;
                case RESIZE_RIGHT | RESIZE_TOP -> Cursor.NE_RESIZE_CURSOR;
                case RESIZE_LEFT | RESIZE_BOTTOM -> Cursor.SW_RESIZE_CURSOR;
                case RESIZE_RIGHT | RESIZE_BOTTOM -> Cursor.SE_RESIZE_CURSOR;
                default -> Cursor.DEFAULT_CURSOR;
            };
        }

        /** Shifts lower icon-strip buttons below open floating windows so concurrent flyouts never overlap. */
        private void relayoutFloatingWindows() {
            for (final RightDockPanel dock : trackedDocks) {
                if (dock.isExpanded()) {
                    continue;
                }
                dock.resetAllAnchorSpacers();
                dock.layoutIconStripNow();

                final List<FloatingEntry> dockedEntries = new ArrayList<>();
                for (final FloatingEntry entry : floatingEntries.values()) {
                    if (entry.userPositioned().get()) {
                        continue;
                    }
                    final JComponent button = entry.anchor().component();
                    if (button.isShowing() && RightDockPanel.findFor(button).orElse(null) == dock) {
                        dockedEntries.add(entry);
                    }
                }
                if (dockedEntries.isEmpty()) {
                    continue;
                }
                dockedEntries.sort(Comparator.comparingInt(
                        item -> item.anchor().component().getLocationOnScreen().y));

                final int dockHeight = dock.getHeight() > 0 ? dock.getHeight() : DEFAULT_HEIGHT * 2;
                final int availableHeight =
                        Math.max(MIN_STACKED_HEIGHT, dockHeight - STACK_TOP_RESERVE - STACK_BOTTOM_RESERVE);
                final int count = dockedEntries.size();
                int totalPreferred = (count - 1) * ANCHOR_GAP;
                for (final FloatingEntry entry : dockedEntries) {
                    totalPreferred += clampSize(entry.anchor().component(), entry.preferredSize()).height;
                }
                final int perEntryCap = totalPreferred <= availableHeight
                        ? Integer.MAX_VALUE
                        : Math.max(MIN_STACKED_HEIGHT, (availableHeight - (count - 1) * ANCHOR_GAP) / count);

                int minNextTopY = Integer.MIN_VALUE;
                for (final FloatingEntry entry : dockedEntries) {
                    dock.layoutIconStripNow();
                    final JComponent button = entry.anchor().component();
                    final Point buttonLoc = button.getLocationOnScreen();
                    final int buttonHeight = Math.max(1, button.getHeight());
                    final Dimension clamped = clampSize(button, entry.preferredSize());
                    final Dimension targetSize = new Dimension(clamped.width, Math.min(clamped.height, perEntryCap));
                    final Rectangle placed =
                            positionBesideAnchor(entry.window(), entry.anchor(), targetSize, minNextTopY);
                    entry.expectedBounds().set(new Rectangle(placed));
                    final int nextTopY = placed.y + targetSize.height + ANCHOR_GAP;
                    minNextTopY = nextTopY;
                    final int spacerHeight =
                            Math.max(RightDockPanel.DEFAULT_BUTTON_GAP, nextTopY - (buttonLoc.y + buttonHeight));
                    dock.setAnchorSpacerHeight(button, spacerHeight);
                }
                dock.layoutIconStripNow();
            }
        }

        void bringToFront(final Object token) {
            final FloatingEntry entry = floatingEntries.get(token);
            if (entry != null) {
                entry.window().setVisible(true);
                entry.window().toFront();
            }
        }

        void close(final Object token) {
            for (final Map.Entry<String, DockedEntry> pair : new ArrayList<>(dockedByGroup.entrySet())) {
                if (pair.getValue().token() == token) {
                    releaseDockedGroup(pair.getKey());
                    return;
                }
            }
            final FloatingEntry entry = floatingEntries.remove(token);
            if (entry != null) {
                disposeFloatingWithoutRelease(entry);
                relayoutFloatingWindows();
                if (entry.onRelease() != null) {
                    entry.onRelease().run();
                }
            }
        }

        void dispose() {
            for (final String groupId : new ArrayList<>(dockedByGroup.keySet())) {
                releaseDockedGroup(groupId);
            }
            for (final RightDockPanel tracked : trackedDocks) {
                tracked.setModeChangeHandler(null);
                tracked.setDismissFlyoutsHandler(null);
                tracked.setGroupTransferHandler(null);
                tracked.resetAllAnchorSpacers();
                tracked.layoutIconStripNow();
            }
            trackedDocks.clear();
            final List<FloatingEntry> entries = new ArrayList<>(floatingEntries.values());
            floatingEntries.clear();
            for (final FloatingEntry entry : entries) {
                disposeFloatingWithoutRelease(entry);
                if (entry.onRelease() != null) {
                    entry.onRelease().run();
                }
            }
        }

        boolean isActive(final Object token) {
            for (final DockedEntry entry : dockedByGroup.values()) {
                if (entry.token() == token) {
                    return true;
                }
            }
            return floatingEntries.containsKey(token);
        }

        int openFloatingCountForTest() {
            return floatingEntries.size();
        }

        JDialog dialogForTest(final Object token) {
            final FloatingEntry entry = floatingEntries.get(token);
            return entry == null ? null : entry.window();
        }

        private void transferDockedGroup(
                final RightDockPanel dock, final String sourceGroupId, final String targetGroupId) {
            final DockedEntry moving = dockedByGroup.remove(sourceGroupId);
            if (moving == null || moving.dock() != dock) {
                return;
            }
            dock.clearContent(sourceGroupId);
            releaseDockedGroup(targetGroupId);
            dockedByGroup.put(targetGroupId, moving);
            dock.mountContent(targetGroupId, moving.content());
        }

        private void releaseDockedForDock(final RightDockPanel dock) {
            for (final Map.Entry<String, DockedEntry> pair : new ArrayList<>(dockedByGroup.entrySet())) {
                if (pair.getValue().dock() == dock) {
                    releaseDockedGroup(pair.getKey());
                }
            }
        }

        private void releaseDockedGroup(final String groupId) {
            final DockedEntry entry = dockedByGroup.remove(groupId);
            if (entry == null) {
                return;
            }
            if (entry.dock() != null) {
                entry.dock().clearContent(groupId);
            }
            if (entry.onRelease() != null) {
                entry.onRelease().run();
            }
        }

        private static void disposeFloatingWithoutRelease(final FloatingEntry entry) {
            entry.frameRoot().removeAll();
            entry.window().setVisible(false);
            entry.window().dispose();
        }

        private static JDialog createDialog(final Window owner, final String title) {
            final JDialog dialog = new JDialog(owner, title, ModalityType.MODELESS);
            dialog.setUndecorated(true);
            dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            dialog.getRootPane().putClientProperty(FLYOUT_WINDOW_PROPERTY, Boolean.TRUE);
            dialog.addWindowFocusListener(new WindowAdapter() {
                @Override
                public void windowLostFocus(final WindowEvent event) {
                    if (event.getOppositeWindow() instanceof JFrame popup && popup.isUndecorated()) {
                        EdtDispatch.postDeferred("vertical-toolbar-flyout", () -> fitColorChooser(popup));
                    }
                }
            });
            return dialog;
        }

        /** Cubism can pack the chooser before its color wheel reports its preferred size. */
        private static void fitColorChooser(final JFrame popup) {
            if (!popup.isShowing()
                    || NativeComponentTree.flatten(popup.getContentPane()).stream()
                            .noneMatch(
                                    component -> component.getClass().getName().startsWith(COLOR_CHOOSER_PREFIX))) {
                return;
            }
            final Dimension preferred = popup.getPreferredSize();
            final Rectangle bounds = popup.getBounds();
            if (bounds.width >= preferred.width && bounds.height >= preferred.height) {
                return;
            }
            bounds.width = Math.max(bounds.width, preferred.width);
            bounds.height = Math.max(bounds.height, preferred.height);
            popup.setBounds(FlyoutBoundsStore.clampToVisibleScreen(bounds, popup));
            popup.validate();
            popup.repaint();
        }

        private static void applyBorder(final JPanel panel) {
            final Color borderColor = UIManager.getColor(BORDER_COLOR_KEY);
            panel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(borderColor == null ? Color.GRAY : borderColor),
                    BorderFactory.createEmptyBorder(
                            CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING)));
        }

        private static Dimension clampSize(final JComponent button, final Dimension preferred) {
            final GraphicsConfiguration screen = button.getGraphicsConfiguration();
            if (screen == null) {
                return new Dimension(preferred);
            }
            final Rectangle bounds = screen.getBounds();
            final Insets insets = button.getToolkit().getScreenInsets(screen);
            final int maxWidth = Math.max(DEFAULT_WIDTH, bounds.width - insets.left - insets.right - ANCHOR_GAP * 2);
            final int maxHeight = Math.max(DEFAULT_HEIGHT, bounds.height - insets.top - insets.bottom - ANCHOR_GAP * 2);
            return new Dimension(Math.min(preferred.width, maxWidth), Math.min(preferred.height, maxHeight));
        }

        /** Re-applies programmatic bounds if an X11 window manager overrides initial dialog placement. */
        private static void installInitialPlacementGuard(final JDialog dialog, final FloatingEntry entry) {
            dialog.addComponentListener(new ComponentAdapter() {
                private int restores;

                @Override
                public void componentMoved(final ComponentEvent event) {
                    restoreIfOverridden();
                }

                @Override
                public void componentResized(final ComponentEvent event) {
                    restoreIfOverridden();
                }

                private void restoreIfOverridden() {
                    final Rectangle expected = entry.expectedBounds().get();
                    if (expected == null || restores >= MAX_INITIAL_PLACEMENT_RESTORES) {
                        dialog.removeComponentListener(this);
                        return;
                    }
                    if (!dialog.getBounds().equals(expected)) {
                        restores++;
                        if (restores >= MAX_INITIAL_PLACEMENT_RESTORES) {
                            dialog.removeComponentListener(this);
                        }
                        dialog.setBounds(expected);
                    }
                }
            });
        }

        private static Rectangle positionBesideAnchor(
                final JDialog dialog, final FlyoutAnchor anchor, final Dimension size, final int minTopY) {
            final JComponent button = anchor.component();
            if (!button.isShowing()) {
                dialog.setSize(size);
                return new Rectangle(dialog.getX(), dialog.getY(), size.width, size.height);
            }
            final Point point = button.getLocationOnScreen();
            final int desiredY = minTopY == Integer.MIN_VALUE ? point.y : Math.max(point.y, minTopY);
            final GraphicsConfiguration screen = button.getGraphicsConfiguration();
            if (screen == null) {
                final Rectangle target =
                        new Rectangle(point.x - size.width - ANCHOR_GAP, desiredY, size.width, size.height);
                dialog.setBounds(target);
                return target;
            }
            final Rectangle bounds = screen.getBounds();
            final Insets insets = button.getToolkit().getScreenInsets(screen);
            final int firstX = bounds.x + insets.left;
            final int lastX = bounds.x + bounds.width - insets.right - size.width;
            final int leftX = point.x - size.width - ANCHOR_GAP;
            final int rightX = point.x + button.getWidth() + ANCHOR_GAP;
            final boolean openLeft =
                    anchor.opensLeft() ? leftX >= firstX || rightX > lastX : rightX > lastX && leftX >= firstX;
            final int minScreenY = bounds.y + insets.top;
            final int maxScreenY = Math.max(minScreenY, bounds.y + bounds.height - insets.bottom - size.height);
            final int clampedY = minTopY == Integer.MIN_VALUE
                    ? Math.max(minScreenY, Math.min(desiredY, maxScreenY))
                    : Math.max(minTopY, Math.min(desiredY, Math.max(minTopY, maxScreenY)));
            final Rectangle target = new Rectangle(
                    Math.max(firstX, Math.min(openLeft ? leftX : rightX, lastX)), clampedY, size.width, size.height);
            dialog.setBounds(target);
            return target;
        }
    }
}

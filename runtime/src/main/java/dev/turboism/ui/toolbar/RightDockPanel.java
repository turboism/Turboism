package dev.turboism.ui.toolbar;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Point;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;

/**
 * Shared right-edge vertical toolbar dock with Photoshop-style collapsed icon-strip mode
 * and expanded multi-row tabbed panel mode with smooth width transition animation.
 */
public final class RightDockPanel extends JPanel {

    public static final String PANEL_NAME = "turboism:vertical-toolbar:right-strip";
    public static final String TOGGLE_BUTTON_NAME = "turboism:vertical-toolbar:expand-toggle";
    public static final String COLLAPSE_BUTTON_NAME = "turboism:vertical-toolbar:collapse-toggle";
    public static final String TAB_BAR_NAME = "turboism:vertical-toolbar:tab-bar";
    public static final String EXPAND_GLYPH = "\u00AB";
    public static final String COLLAPSE_GLYPH = "\u00BB";

    static final int STRIP_WIDTH = 32;
    static final int DEFAULT_EXPANDED_WIDTH = 320;
    static final int MIN_EXPANDED_WIDTH = 220;
    static final int MAX_EXPANDED_WIDTH = 640;

    private static final int TOGGLE_WIDTH = 28;
    private static final int TOGGLE_HEIGHT = 20;
    private static final int HEADER_HEIGHT = 22;
    /** Client-property key storing the vertical spacer below each collapsed icon-strip button. */
    public static final String ANCHOR_SPACER_PROPERTY = "turboism.rightDock.anchorSpacer";

    /** Default vertical gap in pixels between adjacent collapsed icon-strip buttons. */
    public static final int DEFAULT_BUTTON_GAP = 4;

    private static final int STRIP_PADDING = 2;
    private static final int TOGGLE_GAP = 2;
    private static final int RESIZE_HANDLE_WIDTH = 4;
    private static final int CONTENT_PADDING = 6;
    private static final int TAB_GAP = 2;
    private static final int TAB_PAD_Y = 3;
    private static final int TAB_PAD_X = 8;
    private static final int MIN_HEIGHT = 28;
    private static final int PREFERRED_HEIGHT = 200;
    private static final float TOGGLE_FONT_SIZE = 12f;
    private static final int ANIMATION_DURATION_MS = 160;
    private static final int ANIMATION_FRAME_MS = 16;
    private static final String BORDER_COLOR_KEY = "Separator.foreground";
    private static final String SELECTION_BG_KEY = "TabbedPane.selected";
    private static final String ACCENT_COLOR_KEY = "Component.focusColor";
    private static final String PANEL_BG_KEY = "Panel.background";
    private static final Color FALLBACK_ACCENT = new Color(76, 139, 245);

    /** Registered tab entry mirroring a button contributed to the vertical strip. */
    public record TabEntry(String id, String title, Component anchor, Runnable trigger) {
        public TabEntry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(anchor, "anchor");
            Objects.requireNonNull(trigger, "trigger");
        }
    }

    private final JPanel iconStrip;
    private final JPanel stripSlots;
    private final JButton expandButton;
    private final JButton collapseButton;
    private final JPanel expandedPane;
    private final JPanel tabBar;
    private final JPanel expandedContent;
    private final List<TabEntry> tabs = new ArrayList<>();
    private final Map<String, JButton> tabButtons = new LinkedHashMap<>();
    private String lastTabId;
    private String activeTabId;
    private Consumer<Boolean> modeChangeHandler;
    private Runnable dismissFlyoutsHandler;
    private boolean expanded;
    private int expandedWidth = DEFAULT_EXPANDED_WIDTH;
    private int currentWidth = STRIP_WIDTH;
    private Timer widthTimer;

    /** Creates a collapsed right-edge vertical toolbar dock with multi-row expanded tab bar. */
    public RightDockPanel() {
        super(new BorderLayout());
        setName(PANEL_NAME);

        expandButton = createChevronButton(EXPAND_GLYPH, TOGGLE_BUTTON_NAME, this::expand);
        collapseButton = createChevronButton(COLLAPSE_GLYPH, COLLAPSE_BUTTON_NAME, this::collapse);

        stripSlots = new JPanel();
        stripSlots.setLayout(new BoxLayout(stripSlots, BoxLayout.Y_AXIS));
        stripSlots.setOpaque(false);
        stripSlots.setAlignmentX(Component.CENTER_ALIGNMENT);

        iconStrip = new JPanel();
        iconStrip.setLayout(new BoxLayout(iconStrip, BoxLayout.Y_AXIS));
        iconStrip.setBorder(
                BorderFactory.createEmptyBorder(STRIP_PADDING, STRIP_PADDING, STRIP_PADDING, STRIP_PADDING));
        iconStrip.setMinimumSize(new Dimension(STRIP_WIDTH, MIN_HEIGHT));
        iconStrip.setPreferredSize(new Dimension(STRIP_WIDTH, PREFERRED_HEIGHT));
        iconStrip.setMaximumSize(new Dimension(STRIP_WIDTH, Integer.MAX_VALUE));
        iconStrip.add(expandButton);
        iconStrip.add(Box.createVerticalStrut(TOGGLE_GAP));
        iconStrip.add(stripSlots);

        final JPanel topBar = new JPanel(new BorderLayout());
        topBar.setPreferredSize(new Dimension(DEFAULT_EXPANDED_WIDTH, HEADER_HEIGHT));
        topBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, resolveBorderColor()));
        topBar.add(collapseButton, BorderLayout.EAST);

        tabBar = new JPanel(new WrapTabLayout(TAB_GAP, TAB_GAP));
        tabBar.setName(TAB_BAR_NAME);
        tabBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, resolveBorderColor()),
                BorderFactory.createEmptyBorder(TAB_GAP, TAB_GAP, TAB_GAP, TAB_GAP)));

        final JPanel expandedHeader = new JPanel(new BorderLayout());
        expandedHeader.add(topBar, BorderLayout.NORTH);
        expandedHeader.add(tabBar, BorderLayout.CENTER);

        expandedContent = new JPanel(new BorderLayout());
        expandedContent.setBorder(
                BorderFactory.createEmptyBorder(CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING));

        final JPanel expandedBody = new JPanel(new BorderLayout());
        expandedBody.add(expandedHeader, BorderLayout.NORTH);
        expandedBody.add(expandedContent, BorderLayout.CENTER);

        expandedPane = new JPanel(new BorderLayout());
        expandedPane.add(createResizeHandle(), BorderLayout.WEST);
        expandedPane.add(expandedBody, BorderLayout.CENTER);
        expandedPane.setVisible(false);

        add(expandedPane, BorderLayout.CENTER);
        add(iconStrip, BorderLayout.EAST);
        applyWidth(STRIP_WIDTH);
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & (HierarchyEvent.SHOWING_CHANGED | HierarchyEvent.DISPLAYABILITY_CHANGED)) != 0
                    && !isShowing()) {
                dismissAndCollapse();
            }
        });
    }

    /** Finds the enclosing right dock for a vertical-toolbar anchor button, if present. */
    public static Optional<RightDockPanel> findFor(final Component component) {
        if (component == null) {
            return Optional.empty();
        }
        final Component ancestor = SwingUtilities.getAncestorOfClass(RightDockPanel.class, component);
        return ancestor instanceof RightDockPanel dock ? Optional.of(dock) : Optional.empty();
    }

    /** Returns the container that hosts contributed plugin icon strips. */
    public JPanel stripSlots() {
        return stripSlots;
    }

    /** Returns whether the dock is currently in expanded multi-tab mode. */
    public boolean isExpanded() {
        return expanded;
    }

    /** Returns the target expanded panel width in pixels. */
    public int expandedWidth() {
        return expandedWidth;
    }

    /** Registers a tab entry corresponding to a contributed vertical-toolbar button. */
    public void registerTab(final TabEntry entry) {
        Objects.requireNonNull(entry, "entry");
        tabs.add(entry);
        rebuildTabBar();
    }

    /** Unregisters all tab entries belonging to a removed toolbar contribution. */
    public void unregisterTabs(final List<TabEntry> removed) {
        if (removed.isEmpty()) {
            return;
        }
        tabs.removeAll(removed);
        for (final TabEntry entry : removed) {
            if (entry.id().equals(lastTabId)) {
                lastTabId = null;
            }
            if (entry.id().equals(activeTabId)) {
                activeTabId = null;
            }
        }
        rebuildTabBar();
    }

    /** Records the most recently triggered tab ID so expanding reopens it by default. */
    public void recordActiveTabId(final String tabId) {
        this.lastTabId = tabId;
        this.activeTabId = tabId;
        updateTabStyles();
    }

    /** Updates the highlighted tab based on the anchor component currently shown in the host. */
    public void markActiveAnchor(final Component anchor) {
        for (final TabEntry entry : tabs) {
            if (entry.anchor() == anchor) {
                recordActiveTabId(entry.id());
                return;
            }
        }
    }

    /** Invokes the registered toggle trigger for the given anchor component if present. */
    public boolean triggerTabForAnchor(final Component anchor) {
        for (final TabEntry entry : tabs) {
            if (entry.anchor() == anchor) {
                entry.trigger().run();
                return true;
            }
        }
        return false;
    }

    /** Sets the vertical spacer height below an icon-strip anchor so lower buttons clear an open flyout. */
    public void setAnchorSpacerHeight(final Component anchor, final int height) {
        if (anchor instanceof JComponent swing
                && swing.getClientProperty(ANCHOR_SPACER_PROPERTY) instanceof Box.Filler spacer) {
            final int clamped = Math.max(DEFAULT_BUTTON_GAP, height);
            final Dimension size = new Dimension(0, clamped);
            spacer.changeShape(size, size, size);
        }
    }

    /** Resets every icon-strip anchor spacer back to the default compact button gap. */
    public void resetAllAnchorSpacers() {
        for (final TabEntry entry : tabs) {
            setAnchorSpacerHeight(entry.anchor(), DEFAULT_BUTTON_GAP);
        }
    }

    /** Synchronously lays out the collapsed icon strip so button screen positions reflect updated spacers. */
    public void layoutIconStripNow() {
        iconStrip.invalidate();
        stripSlots.invalidate();
        for (final Component child : stripSlots.getComponents()) {
            child.invalidate();
        }
        iconStrip.validate();
        iconStrip.doLayout();
        stripSlots.doLayout();
        for (final Component child : stripSlots.getComponents()) {
            if (child instanceof java.awt.Container container) {
                container.doLayout();
            }
        }
        iconStrip.repaint();
    }

    /** Attaches the flyout host callback notified when switching between collapsed and expanded mode. */
    public void setModeChangeHandler(final Consumer<Boolean> handler) {
        this.modeChangeHandler = handler;
    }

    /** Attaches the flyout host callback that closes all floating flyouts anchored to this dock. */
    public void setDismissFlyoutsHandler(final Runnable handler) {
        this.dismissFlyoutsHandler = handler;
    }

    /** Immediately collapses the dock and closes all open floating flyouts anchored to it. */
    public void dismissAndCollapse() {
        if (expanded) {
            stopAnimation();
            expanded = false;
            final TabEntry activeEntry = findTabById(activeTabId);
            final boolean hadContent = hasMountedContent();
            expandedPane.setVisible(false);
            iconStrip.setVisible(true);
            activeTabId = null;
            updateTabStyles();
            applyWidth(STRIP_WIDTH);
            if (hadContent && activeEntry != null) {
                activeEntry.trigger().run();
            }
            if (modeChangeHandler != null) {
                modeChangeHandler.accept(false);
            }
            refreshLayout();
        }
        if (dismissFlyoutsHandler != null) {
            dismissFlyoutsHandler.run();
        }
    }

    /** Switches the dock to expanded multi-tab mode, hiding the icon strip with a smooth transition. */
    public void expand() {
        if (expanded) {
            return;
        }
        stopAnimation();
        expanded = true;
        iconStrip.setVisible(false);
        expandedPane.setVisible(true);
        rebuildTabBar();

        if (modeChangeHandler != null) {
            modeChangeHandler.accept(true);
        }
        if (expandedContent.getComponentCount() == 0) {
            final TabEntry target = resolveInitialTab();
            if (target != null) {
                activateTab(target);
            }
        }
        animateWidth(currentWidth, expandedWidth, null);
    }

    /** Switches the dock back to collapsed icon-strip mode with a smooth shrink transition. */
    public void collapse() {
        if (!expanded) {
            return;
        }
        stopAnimation();
        expanded = false;
        animateWidth(currentWidth, STRIP_WIDTH, () -> {
            final TabEntry activeEntry = findTabById(activeTabId);
            final boolean hadContent = hasMountedContent();
            expandedPane.setVisible(false);
            iconStrip.setVisible(true);
            activeTabId = null;
            updateTabStyles();
            if (hadContent && activeEntry != null) {
                activeEntry.trigger().run();
            }
            if (modeChangeHandler != null) {
                modeChangeHandler.accept(false);
            }
            refreshLayout();
        });
    }

    /** Mounts live panel content inside the docked expanded area. */
    public void mountContent(final JComponent content) {
        Objects.requireNonNull(content, "content");
        expandedContent.removeAll();
        expandedContent.add(content, BorderLayout.CENTER);
        expandedContent.revalidate();
        expandedContent.repaint();
        refreshLayout();
    }

    /** Clears mounted content from the docked expanded area without altering mode. */
    public void clearContent() {
        expandedContent.removeAll();
        expandedContent.revalidate();
        expandedContent.repaint();
    }

    /** Returns whether the expanded content area currently holds a mounted component. */
    public boolean hasMountedContent() {
        return expandedContent.getComponentCount() > 0;
    }

    /** Returns the number of tabs currently displayed in the expanded multi-row tab bar. */
    public int tabCount() {
        return tabButtons.size();
    }

    private TabEntry resolveInitialTab() {
        if (lastTabId != null) {
            for (final TabEntry entry : tabs) {
                if (entry.id().equals(lastTabId)) {
                    return entry;
                }
            }
        }
        return tabs.isEmpty() ? null : tabs.get(0);
    }

    private TabEntry findTabById(final String id) {
        if (id == null) {
            return null;
        }
        for (final TabEntry entry : tabs) {
            if (entry.id().equals(id)) {
                return entry;
            }
        }
        return null;
    }

    private void activateTab(final TabEntry entry) {
        if (expanded && entry.id().equals(activeTabId) && hasMountedContent()) {
            return;
        }
        final TabEntry previous = expanded && hasMountedContent() ? findTabById(activeTabId) : null;
        if (previous != null && !previous.equals(entry)) {
            previous.trigger().run();
        }
        recordActiveTabId(entry.id());
        entry.trigger().run();
    }

    private void rebuildTabBar() {
        tabBar.removeAll();
        tabButtons.clear();
        for (final TabEntry entry : tabs) {
            final JButton tab = new JButton(entry.title());
            tab.setFocusable(false);
            tab.setMargin(new Insets(TAB_PAD_Y, TAB_PAD_X, TAB_PAD_Y, TAB_PAD_X));
            tab.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            tab.addActionListener(ignored -> activateTab(entry));
            tabButtons.put(entry.id(), tab);
            tabBar.add(tab);
        }
        updateTabStyles();
        tabBar.revalidate();
        tabBar.repaint();
    }

    private void updateTabStyles() {
        final Color borderColor = resolveBorderColor();
        final Color accentColor = resolveAccentColor();
        final Color selectedBg = UIManager.getColor(SELECTION_BG_KEY);
        final Color panelBg = UIManager.getColor(PANEL_BG_KEY);
        for (final Map.Entry<String, JButton> item : tabButtons.entrySet()) {
            final boolean active = item.getKey().equals(activeTabId);
            final JButton tab = item.getValue();
            tab.setContentAreaFilled(active);
            tab.setOpaque(active);
            if (active) {
                tab.setBackground(selectedBg != null ? selectedBg : panelBg);
                tab.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(2, 1, 0, 1, accentColor),
                        BorderFactory.createEmptyBorder(TAB_PAD_Y - 1, TAB_PAD_X, TAB_PAD_Y, TAB_PAD_X)));
            } else {
                tab.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(1, 1, 0, 1, borderColor),
                        BorderFactory.createEmptyBorder(TAB_PAD_Y, TAB_PAD_X, TAB_PAD_Y, TAB_PAD_X)));
            }
        }
    }

    private void animateWidth(final int fromWidth, final int toWidth, final Runnable onComplete) {
        stopAnimation();
        if (!isShowing() || fromWidth == toWidth) {
            applyWidth(toWidth);
            if (onComplete != null) {
                onComplete.run();
            }
            return;
        }
        final long startNanos = System.nanoTime();
        final long durationNanos = ANIMATION_DURATION_MS * 1_000_000L;
        widthTimer = new Timer(ANIMATION_FRAME_MS, ignored -> {
            final double raw = Math.min(1.0, (double) (System.nanoTime() - startNanos) / durationNanos);
            final double eased = 1.0 - Math.pow(1.0 - raw, 3.0);
            final int next = (int) Math.round(fromWidth + (toWidth - fromWidth) * eased);
            applyWidth(next);
            if (raw >= 1.0) {
                stopAnimation();
                applyWidth(toWidth);
                if (onComplete != null) {
                    onComplete.run();
                }
            }
        });
        widthTimer.setCoalesce(true);
        widthTimer.start();
    }

    private void stopAnimation() {
        if (widthTimer != null) {
            widthTimer.stop();
            widthTimer = null;
        }
    }

    private JButton createChevronButton(final String glyph, final String name, final Runnable action) {
        final JButton button = new JButton(glyph);
        button.setName(name);
        button.setAlignmentX(Component.CENTER_ALIGNMENT);
        button.setFocusable(false);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setOpaque(false);
        button.setMargin(new Insets(0, 0, 0, 0));
        button.setFont(button.getFont().deriveFont(Font.BOLD, TOGGLE_FONT_SIZE));
        final Dimension size = new Dimension(TOGGLE_WIDTH, TOGGLE_HEIGHT);
        button.setMinimumSize(size);
        button.setPreferredSize(size);
        button.setMaximumSize(size);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.addActionListener(ignored -> action.run());
        return button;
    }

    private JComponent createResizeHandle() {
        final JPanel handle = new JPanel();
        handle.setOpaque(false);
        handle.setPreferredSize(new Dimension(RESIZE_HANDLE_WIDTH, PREFERRED_HEIGHT));
        handle.setCursor(Cursor.getPredefinedCursor(Cursor.W_RESIZE_CURSOR));
        final MouseAdapter drag = new MouseAdapter() {
            private int startScreenX;
            private int startWidth;

            @Override
            public void mousePressed(final MouseEvent event) {
                stopAnimation();
                final Point screen = event.getLocationOnScreen();
                startScreenX = screen.x;
                startWidth = expandedWidth;
            }

            @Override
            public void mouseDragged(final MouseEvent event) {
                if (!expanded) {
                    return;
                }
                final Point screen = event.getLocationOnScreen();
                final int delta = startScreenX - screen.x;
                final int clamped = Math.max(MIN_EXPANDED_WIDTH, Math.min(MAX_EXPANDED_WIDTH, startWidth + delta));
                if (clamped != expandedWidth) {
                    expandedWidth = clamped;
                    applyWidth(expandedWidth);
                    tabBar.revalidate();
                    tabBar.repaint();
                }
            }
        };
        handle.addMouseListener(drag);
        handle.addMouseMotionListener(drag);
        return handle;
    }

    private void applyWidth(final int width) {
        currentWidth = width;
        setMinimumSize(new Dimension(width, MIN_HEIGHT));
        setPreferredSize(new Dimension(width, PREFERRED_HEIGHT));
        setMaximumSize(new Dimension(width, Integer.MAX_VALUE));
        refreshLayout();
    }

    private void refreshLayout() {
        revalidate();
        repaint();
        if (getParent() != null) {
            getParent().revalidate();
            getParent().repaint();
        }
    }

    private static Color resolveBorderColor() {
        final Color color = UIManager.getColor(BORDER_COLOR_KEY);
        return color == null ? Color.GRAY : color;
    }

    private static Color resolveAccentColor() {
        final Color color = UIManager.getColor(ACCENT_COLOR_KEY);
        return color == null ? FALLBACK_ACCENT : color;
    }

    /** FlowLayout subclass that wraps tab buttons cleanly across multiple rows as width changes. */
    private final class WrapTabLayout extends FlowLayout {

        private WrapTabLayout(final int hgap, final int vgap) {
            super(FlowLayout.LEFT, hgap, vgap);
        }

        @Override
        public Dimension preferredLayoutSize(final Container target) {
            return computeSize(target, true);
        }

        @Override
        public Dimension minimumLayoutSize(final Container target) {
            final Dimension minimum = computeSize(target, false);
            minimum.width -= (getHgap() + 1);
            return minimum;
        }

        private Dimension computeSize(final Container target, final boolean preferred) {
            synchronized (target.getTreeLock()) {
                int targetWidth = target.getWidth();
                if (targetWidth <= 0) {
                    targetWidth = Math.max(MIN_EXPANDED_WIDTH, expandedWidth) - RESIZE_HANDLE_WIDTH;
                }
                final Insets insets = target.getInsets();
                final int maxWidth = Math.max(1, targetWidth - (insets.left + insets.right + getHgap() * 2));
                int width = 0;
                int height = insets.top + insets.bottom + getVgap() * 2;
                int rowWidth = 0;
                int rowHeight = 0;
                for (int index = 0; index < target.getComponentCount(); index++) {
                    final Component member = target.getComponent(index);
                    if (!member.isVisible()) {
                        continue;
                    }
                    final Dimension d = preferred ? member.getPreferredSize() : member.getMinimumSize();
                    if (rowWidth > 0 && rowWidth + getHgap() + d.width > maxWidth) {
                        width = Math.max(width, rowWidth);
                        height += rowHeight + getVgap();
                        rowWidth = 0;
                        rowHeight = 0;
                    }
                    if (rowWidth > 0) {
                        rowWidth += getHgap();
                    }
                    rowWidth += d.width;
                    rowHeight = Math.max(rowHeight, d.height);
                }
                width = Math.max(width, rowWidth);
                height += rowHeight;
                return new Dimension(width + insets.left + insets.right + getHgap() * 2, height);
            }
        }
    }
}

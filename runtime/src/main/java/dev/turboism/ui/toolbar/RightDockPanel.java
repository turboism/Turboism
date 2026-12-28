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
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicSplitPaneUI;

/**
 * Shared right-edge vertical toolbar dock with Photoshop-style collapsed icon-strip mode
 * and expanded multi-row tabbed panel mode with instant width transitions.
 */
public final class RightDockPanel extends JPanel {

    /** Panel name. */
    public static final String PANEL_NAME = "turboism:vertical-toolbar:right-strip";
    /** Toggle button name. */
    public static final String TOGGLE_BUTTON_NAME = "turboism:vertical-toolbar:expand-toggle";
    /** Collapse button name. */
    public static final String COLLAPSE_BUTTON_NAME = "turboism:vertical-toolbar:collapse-toggle";
    /** Tab bar name. */
    public static final String TAB_BAR_NAME = "turboism:vertical-toolbar:tab-bar";
    /** Expand glyph. */
    public static final String EXPAND_GLYPH = "\u00AB";
    /** Collapse glyph. */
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

    /** Default group ID used when all sidebar panels share a single group. */
    public static final String DEFAULT_GROUP_ID = "default";

    /** Client-property key storing the group ID on each contributed icon-strip panel. */
    public static final String STRIP_GROUP_PROPERTY = "turboism.rightDock.stripGroup";

    private static final String GROUP_DIVIDER_PROPERTY = "turboism.rightDock.groupDivider";
    private static final String GROUP_ID_PREFIX = "palette.flyout.group.";
    private static final int MAX_GROUPS = 3;
    private static final int TAB_DRAG_THRESHOLD_PX = 8;
    private static final int NEW_GROUP_DROP_ZONE_PX = 28;
    private static final int GROUP_SPLITTER_SIZE = 5;
    private static final int GROUP_DIVIDER_INSET_X = 4;
    private static final int GROUP_DIVIDER_HEIGHT = 12;
    private static final Color FALLBACK_DIVIDER_COLOR = new Color(148, 148, 148);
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
    private static final String BORDER_COLOR_KEY = "Separator.foreground";
    private static final String SELECTION_BG_KEY = "TabbedPane.selected";
    private static final String ACCENT_COLOR_KEY = "Component.focusColor";
    private static final String PANEL_BG_KEY = "Panel.background";
    private static final Color FALLBACK_ACCENT = new Color(76, 139, 245);

    /**
     * Registered tab entry mirroring a button contributed to the vertical strip.
     *
     * @param id the id
     * @param title the title
     * @param anchor the anchor
     * @param trigger the trigger
     * @param groupId the group id
     */
    public record TabEntry(String id, String title, Component anchor, Runnable trigger, String groupId) {
        /**
         * Creates a new {@code TabEntry} instance.
         *
         * @param id the id
         * @param title the title
         * @param anchor the anchor
         * @param trigger the trigger
         * @param groupId the group id
         */
        public TabEntry {
            id = Objects.requireNonNull(id, "id");
            title = Objects.requireNonNull(title, "title");
            anchor = Objects.requireNonNull(anchor, "anchor");
            trigger = Objects.requireNonNull(trigger, "trigger");
            groupId = groupId == null || groupId.isBlank() ? DEFAULT_GROUP_ID : groupId;
        }

        /**
         * Creates a new {@code TabEntry} instance.
         *
         * @param id the id
         * @param title the title
         * @param anchor the anchor
         * @param trigger the trigger
         */
        public TabEntry(final String id, final String title, final Component anchor, final Runnable trigger) {
            this(id, title, anchor, trigger, DEFAULT_GROUP_ID);
        }
    }

    private final class GroupPane {
        final String groupId;
        final JPanel root = new JPanel(new BorderLayout());
        final JPanel tabBar = new JPanel(new WrapTabLayout(TAB_GAP, TAB_GAP));
        final JPanel contentArea = new JPanel(new BorderLayout());
        final Map<String, JButton> tabButtons = new LinkedHashMap<>();
        String activeTabId;
        String lastTabId;

        GroupPane(final String groupId, final Color borderColor) {
            this.groupId = groupId;
            tabBar.setName(TAB_BAR_NAME + "." + groupId);
            tabBar.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, borderColor),
                    BorderFactory.createEmptyBorder(TAB_GAP, TAB_GAP, TAB_GAP, TAB_GAP)));
            contentArea.setBorder(BorderFactory.createEmptyBorder(
                    CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING, CONTENT_PADDING));
            root.setMinimumSize(new Dimension(MIN_EXPANDED_WIDTH, HEADER_HEIGHT * 2));
            root.add(tabBar, BorderLayout.NORTH);
            root.add(contentArea, BorderLayout.CENTER);
        }

        boolean hasMountedContent() {
            return contentArea.getComponentCount() > 0;
        }
    }

    private record DropTarget(String targetGroupId, GroupPane pane, boolean bottomSplit) {}

    /** Layout store. */
    private final RightDockLayoutStore layoutStore;
    /** Icon strip. */
    private final JPanel iconStrip;
    /** Strip slots. */
    private final JPanel stripSlots;
    /** Expand button. */
    private final JButton expandButton;
    /** Collapse button. */
    private final JButton collapseButton;
    /** Expanded pane. */
    private final JPanel expandedPane;
    /** Expanded groups container. */
    private final JPanel expandedGroupsContainer;
    /** Tabs. */
    private final List<TabEntry> tabs = new ArrayList<>();
    /** Group panes. */
    private final Map<String, GroupPane> groupPanes = new LinkedHashMap<>();
    /** Highlighted drop pane. */
    private GroupPane highlightedDropPane;
    /** Highlighted bottom split. */
    private boolean highlightedBottomSplit;
    /** Suppress next tab click. */
    private boolean suppressNextTabClick;
    /** Mode change handler. */
    private Consumer<Boolean> modeChangeHandler;
    /** Dismiss flyouts handler. */
    private Runnable dismissFlyoutsHandler;
    /** Group transfer handler. */
    private BiConsumer<String, String> groupTransferHandler;
    /** Expanded. */
    private boolean expanded;
    /** Expanded width. */
    private int expandedWidth;

    /** Creates a collapsed right-edge vertical toolbar dock with multi-row expanded tab bar. */
    public RightDockPanel() {
        this(RightDockLayoutStore.defaultStore());
    }

    /**
     * Creates a dock backed by an explicit layout file for unit tests.
     *
     * @param file the file
     * @return the for layout file for test
     */
    public static RightDockPanel forLayoutFileForTest(final java.nio.file.Path file) {
        return new RightDockPanel(RightDockLayoutStore.forFile(file));
    }

    RightDockPanel(final RightDockLayoutStore layoutStore) {
        super(new BorderLayout());
        this.layoutStore = Objects.requireNonNull(layoutStore, "layoutStore");
        this.expandedWidth = layoutStore
                .readExpandedWidth(MIN_EXPANDED_WIDTH, MAX_EXPANDED_WIDTH)
                .orElse(DEFAULT_EXPANDED_WIDTH);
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

        expandedGroupsContainer = new JPanel(new BorderLayout());

        final JPanel expandedBody = new JPanel(new BorderLayout());
        expandedBody.add(topBar, BorderLayout.NORTH);
        expandedBody.add(expandedGroupsContainer, BorderLayout.CENTER);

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

    /**
     * Finds the enclosing right dock for a vertical-toolbar anchor button, if present.
     *
     * @param component the component
     * @return the for
     */
    public static Optional<RightDockPanel> findFor(final Component component) {
        if (component == null) {
            return Optional.empty();
        }
        final Component ancestor = SwingUtilities.getAncestorOfClass(RightDockPanel.class, component);
        return ancestor instanceof RightDockPanel dock ? Optional.of(dock) : Optional.empty();
    }

    /**
     * Returns the container that hosts contributed plugin icon strips.
     *
     * @return the strip slots
     */
    public JPanel stripSlots() {
        return stripSlots;
    }

    /**
     * Returns whether the dock is currently in expanded multi-tab mode.
     *
     * @return {@code true} if is expanded
     */
    public boolean isExpanded() {
        return expanded;
    }

    /**
     * Returns the target expanded panel width in pixels.
     *
     * @return the expanded width
     */
    public int expandedWidth() {
        return expandedWidth;
    }

    /**
     * Registers a tab entry corresponding to a contributed vertical-toolbar button.
     *
     * @param entry the entry
     */
    public void registerTab(final TabEntry entry) {
        Objects.requireNonNull(entry, "entry");
        tabs.add(entry);
        rebuildTabBar();
    }

    /**
     * Unregisters all tab entries belonging to a removed toolbar contribution.
     *
     * @param removed the removed
     */
    public void unregisterTabs(final List<TabEntry> removed) {
        if (removed.isEmpty()) {
            return;
        }
        tabs.removeAll(removed);
        for (final TabEntry entry : removed) {
            final GroupPane pane = groupPanes.get(entry.groupId());
            if (pane != null) {
                if (entry.id().equals(pane.lastTabId)) {
                    pane.lastTabId = null;
                }
                if (entry.id().equals(pane.activeTabId)) {
                    pane.activeTabId = null;
                }
            }
        }
        rebuildTabBar();
    }

    /**
     * Records the most recently triggered tab ID within its group so expanding reopens it by default.
     *
     * @param tabId the tab id
     */
    public void recordActiveTabId(final String tabId) {
        final TabEntry entry = findTabById(tabId);
        if (entry == null) {
            return;
        }
        final GroupPane pane = groupPanes.get(entry.groupId());
        if (pane != null) {
            pane.lastTabId = tabId;
            pane.activeTabId = tabId;
        }
        updateTabStyles();
    }

    /**
     * Updates the highlighted tab based on the anchor component currently shown in the host.
     *
     * @param anchor the anchor
     */
    public void markActiveAnchor(final Component anchor) {
        for (final TabEntry entry : tabs) {
            if (entry.anchor() == anchor) {
                recordActiveTabId(entry.id());
                return;
            }
        }
    }

    /**
     * Returns the group ID owning the given anchor component, defaulting to {@link #DEFAULT_GROUP_ID}.
     *
     * @param anchor the anchor
     * @return the group id for anchor
     */
    public String groupIdForAnchor(final Component anchor) {
        for (final TabEntry entry : tabs) {
            if (entry.anchor() == anchor) {
                return entry.groupId();
            }
        }
        return DEFAULT_GROUP_ID;
    }

    /**
     * Resolves a persisted drag-assigned group ID for a tab when its plugin uses the default group.
     *
     * @param tabId the tab id
     * @param fallbackGroupId the fallback group id
     * @return the resolved persisted group id
     */
    public String resolvePersistedGroupId(final String tabId, final String fallbackGroupId) {
        if (fallbackGroupId != null && !fallbackGroupId.isBlank() && !DEFAULT_GROUP_ID.equals(fallbackGroupId)) {
            return fallbackGroupId;
        }
        return layoutStore.readTabGroup(tabId).orElse(DEFAULT_GROUP_ID);
    }

    /**
     * Moves a registered tab into another group, updating both expanded panes and collapsed strip dividers.
     *
     * @param tabId the tab id
     * @param targetGroupId the target group id
     */
    public void moveTabToGroup(final String tabId, final String targetGroupId) {
        final TabEntry entry = findTabById(tabId);
        if (entry == null
                || targetGroupId == null
                || targetGroupId.isBlank()
                || targetGroupId.equals(entry.groupId())) {
            return;
        }
        final int index = tabs.indexOf(entry);
        if (index < 0) {
            return;
        }
        final String sourceGroupId = entry.groupId();
        final GroupPane sourcePane = groupPanes.get(sourceGroupId);
        final boolean wasMounted = expanded
                && sourcePane != null
                && entry.id().equals(sourcePane.activeTabId)
                && sourcePane.hasMountedContent();
        if (wasMounted) {
            sourcePane.activeTabId = null;
        }

        final TabEntry updated =
                new TabEntry(entry.id(), entry.title(), entry.anchor(), entry.trigger(), targetGroupId);
        tabs.set(index, updated);
        layoutStore.writeTabGroup(entry.id(), targetGroupId);
        relocateAnchorStrip(entry.anchor(), targetGroupId);
        rebuildTabBar();

        if (expanded) {
            if (wasMounted && groupTransferHandler != null) {
                final GroupPane targetPane = groupPanes.get(targetGroupId);
                final TabEntry previousTarget = targetPane != null && targetPane.hasMountedContent()
                        ? findTabById(targetPane.activeTabId)
                        : null;
                if (previousTarget != null && !previousTarget.equals(updated)) {
                    previousTarget.trigger().run();
                }
                recordActiveTabId(updated.id());
                groupTransferHandler.accept(sourceGroupId, targetGroupId);
            } else {
                activateTab(updated);
            }
            final GroupPane remainingSource = groupPanes.get(sourceGroupId);
            if (remainingSource != null && !remainingSource.hasMountedContent()) {
                final TabEntry fallback = resolveInitialTab(remainingSource);
                if (fallback != null) {
                    activateTab(fallback);
                }
            }
        }
        refreshLayout();
    }

    /**
     * Moves an anchor button and its spacer into a collapsed-strip container for the target group.
     *
     * @param anchor the anchor
     * @param targetGroupId the target group id
     */
    public void relocateAnchorStrip(final Component anchor, final String targetGroupId) {
        if (!(anchor instanceof JComponent swing)) {
            return;
        }
        final Object spacerProp = swing.getClientProperty(ANCHOR_SPACER_PROPERTY);
        final Component spacer = spacerProp instanceof Component c ? c : null;
        final java.awt.Container oldParent = swing.getParent();
        if (oldParent != null) {
            oldParent.remove(swing);
            if (spacer != null && spacer.getParent() == oldParent) {
                oldParent.remove(spacer);
            }
            if (oldParent != stripSlots && oldParent.getComponentCount() == 0) {
                stripSlots.remove(oldParent);
            }
        }

        JPanel targetStrip = null;
        for (final Component child : stripSlots.getComponents()) {
            if (child instanceof JPanel panel && targetGroupId.equals(panel.getClientProperty(STRIP_GROUP_PROPERTY))) {
                targetStrip = panel;
                break;
            }
        }
        if (targetStrip == null) {
            targetStrip = new JPanel();
            targetStrip.setLayout(new BoxLayout(targetStrip, BoxLayout.Y_AXIS));
            targetStrip.setOpaque(false);
            targetStrip.setAlignmentX(Component.CENTER_ALIGNMENT);
            targetStrip.putClientProperty(STRIP_GROUP_PROPERTY, targetGroupId);
            stripSlots.add(targetStrip);
        }
        targetStrip.add(swing);
        if (spacer != null) {
            targetStrip.add(spacer);
        }
        refreshStripGroupDividers();
    }

    /** Refreshes horizontal dividers between distinct group strips in the collapsed icon strip. */
    public void refreshStripGroupDividers() {
        final List<Component> strips = new ArrayList<>();
        for (final Component child : stripSlots.getComponents()) {
            if (child instanceof JComponent swing
                    && Boolean.TRUE.equals(swing.getClientProperty(GROUP_DIVIDER_PROPERTY))) {
                continue;
            }
            strips.add(child);
        }
        stripSlots.removeAll();
        String previousGroup = null;
        for (final Component strip : strips) {
            final String group = strip instanceof JComponent swing
                            && swing.getClientProperty(STRIP_GROUP_PROPERTY) instanceof String id
                            && !id.isBlank()
                    ? id
                    : DEFAULT_GROUP_ID;
            if (previousGroup != null && !previousGroup.equals(group)) {
                stripSlots.add(createStripGroupDivider());
            }
            stripSlots.add(strip);
            previousGroup = group;
        }
        stripSlots.revalidate();
        stripSlots.repaint();
    }

    private static JComponent createStripGroupDivider() {
        final JComponent divider = new JComponent() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(final java.awt.Graphics graphics) {
                super.paintComponent(graphics);
                final Color lineColor = UIManager.getColor(BORDER_COLOR_KEY);
                graphics.setColor(lineColor != null ? lineColor : FALLBACK_DIVIDER_COLOR);
                final int y = getHeight() / 2;
                final int left = GROUP_DIVIDER_INSET_X;
                final int right = Math.max(left, getWidth() - GROUP_DIVIDER_INSET_X - 1);
                graphics.drawLine(left, y, right, y);
            }
        };
        divider.putClientProperty(GROUP_DIVIDER_PROPERTY, Boolean.TRUE);
        divider.setOpaque(false);
        divider.setAlignmentX(Component.CENTER_ALIGNMENT);
        final Dimension size = new Dimension(STRIP_WIDTH - 4, GROUP_DIVIDER_HEIGHT);
        divider.setMinimumSize(size);
        divider.setPreferredSize(size);
        divider.setMaximumSize(new Dimension(STRIP_WIDTH, GROUP_DIVIDER_HEIGHT));
        return divider;
    }

    /**
     * Invokes the registered toggle trigger for the given anchor component if present.
     *
     * @param anchor the anchor
     * @return {@code true} if trigger tab for anchor succeeds
     */
    public boolean triggerTabForAnchor(final Component anchor) {
        for (final TabEntry entry : tabs) {
            if (entry.anchor() == anchor) {
                entry.trigger().run();
                return true;
            }
        }
        return false;
    }

    /**
     * Sets the vertical spacer height below an icon-strip anchor so lower buttons clear an open flyout.
     *
     * @param anchor the anchor
     * @param height the height
     */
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

    /**
     * Attaches the flyout host callback notified when switching between collapsed and expanded mode.
     *
     * @param handler the handler
     */
    public void setModeChangeHandler(final Consumer<Boolean> handler) {
        this.modeChangeHandler = handler;
    }

    /**
     * Attaches the flyout host callback that closes all floating flyouts anchored to this dock.
     *
     * @param handler the handler
     */
    public void setDismissFlyoutsHandler(final Runnable handler) {
        this.dismissFlyoutsHandler = handler;
    }

    /**
     * Attaches the flyout host callback that synchronously transfers a mounted panel between groups.
     *
     * @param handler the handler
     */
    public void setGroupTransferHandler(final BiConsumer<String, String> handler) {
        this.groupTransferHandler = handler;
    }

    /** Immediately collapses the dock and closes all open floating flyouts anchored to it. */
    public void dismissAndCollapse() {
        if (expanded) {
            expanded = false;
            final List<TabEntry> activeEntries = collectMountedActiveEntries();
            expandedPane.setVisible(false);
            iconStrip.setVisible(true);
            clearAllActiveTabIds();
            updateTabStyles();
            setWidthMetrics(STRIP_WIDTH);
            for (final TabEntry entry : activeEntries) {
                entry.trigger().run();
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

    /** Switches the dock to expanded multi-group mode, hiding the icon strip immediately. */
    public void expand() {
        if (expanded) {
            return;
        }
        expanded = true;
        iconStrip.setVisible(false);
        expandedPane.setVisible(true);
        rebuildTabBar();

        if (modeChangeHandler != null) {
            modeChangeHandler.accept(true);
        }
        for (final GroupPane pane : new ArrayList<>(groupPanes.values())) {
            if (!pane.hasMountedContent()) {
                final TabEntry target = resolveInitialTab(pane);
                if (target != null) {
                    activateTab(target);
                }
            }
        }
        applyWidth(expandedWidth);
    }

    /** Switches the dock back to collapsed icon-strip mode immediately. */
    public void collapse() {
        if (!expanded) {
            return;
        }
        expanded = false;
        setWidthMetrics(STRIP_WIDTH);
        final List<TabEntry> activeEntries = collectMountedActiveEntries();
        expandedPane.setVisible(false);
        iconStrip.setVisible(true);
        clearAllActiveTabIds();
        updateTabStyles();
        for (final TabEntry entry : activeEntries) {
            entry.trigger().run();
        }
        if (modeChangeHandler != null) {
            modeChangeHandler.accept(false);
        }
        refreshLayout();
    }

    /**
     * Mounts live panel content inside the default group's docked expanded area.
     *
     * @param content the content
     */
    public void mountContent(final JComponent content) {
        mountContent(DEFAULT_GROUP_ID, content);
    }

    /**
     * Mounts live panel content inside the specified group's docked expanded area.
     *
     * @param groupId the group id
     * @param content the content
     */
    public void mountContent(final String groupId, final JComponent content) {
        Objects.requireNonNull(content, "content");
        final GroupPane pane = resolveOrCreateGroupPane(groupId);
        pane.contentArea.removeAll();
        pane.contentArea.add(content, BorderLayout.CENTER);
        pane.contentArea.revalidate();
        pane.contentArea.repaint();
        refreshLayout();
    }

    /** Clears mounted content from all groups' docked expanded areas without altering mode. */
    public void clearContent() {
        for (final GroupPane pane : groupPanes.values()) {
            pane.contentArea.removeAll();
            pane.contentArea.revalidate();
            pane.contentArea.repaint();
        }
    }

    /**
     * Clears mounted content from the specified group's docked expanded area without altering mode.
     *
     * @param groupId the group id
     */
    public void clearContent(final String groupId) {
        final GroupPane pane = groupPanes.get(groupId == null || groupId.isBlank() ? DEFAULT_GROUP_ID : groupId);
        if (pane != null) {
            pane.contentArea.removeAll();
            pane.contentArea.revalidate();
            pane.contentArea.repaint();
        }
    }

    /**
     * Returns whether any expanded group area currently holds a mounted component.
     *
     * @return {@code true} if has mounted content
     */
    public boolean hasMountedContent() {
        for (final GroupPane pane : groupPanes.values()) {
            if (pane.hasMountedContent()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the specified expanded group area currently holds a mounted component.
     *
     * @param groupId the group id
     * @return {@code true} if has mounted content
     */
    public boolean hasMountedContent(final String groupId) {
        final GroupPane pane = groupPanes.get(groupId == null || groupId.isBlank() ? DEFAULT_GROUP_ID : groupId);
        return pane != null && pane.hasMountedContent();
    }

    /**
     * Returns the number of tabs currently displayed across all expanded group tab bars.
     *
     * @return the tab count
     */
    public int tabCount() {
        int total = 0;
        for (final GroupPane pane : groupPanes.values()) {
            total += pane.tabButtons.size();
        }
        return total;
    }

    /**
     * Returns the number of stacked panel groups currently present in expanded mode.
     *
     * @return the group count
     */
    public int groupCount() {
        return groupPanes.size();
    }

    private List<TabEntry> collectMountedActiveEntries() {
        final List<TabEntry> active = new ArrayList<>();
        for (final GroupPane pane : groupPanes.values()) {
            if (pane.hasMountedContent() && pane.activeTabId != null) {
                final TabEntry entry = findTabById(pane.activeTabId);
                if (entry != null) {
                    active.add(entry);
                }
            }
        }
        return active;
    }

    private void clearAllActiveTabIds() {
        for (final GroupPane pane : groupPanes.values()) {
            pane.activeTabId = null;
        }
    }

    private GroupPane resolveOrCreateGroupPane(final String groupId) {
        final String key = groupId == null || groupId.isBlank() ? DEFAULT_GROUP_ID : groupId;
        GroupPane pane = groupPanes.get(key);
        if (pane == null) {
            pane = new GroupPane(key, resolveBorderColor());
            groupPanes.put(key, pane);
            rebuildGroupLayout();
        }
        return pane;
    }

    private TabEntry resolveInitialTab(final GroupPane pane) {
        if (pane.lastTabId != null) {
            for (final TabEntry entry : tabs) {
                if (entry.groupId().equals(pane.groupId) && entry.id().equals(pane.lastTabId)) {
                    return entry;
                }
            }
        }
        for (final TabEntry entry : tabs) {
            if (entry.groupId().equals(pane.groupId)) {
                return entry;
            }
        }
        return null;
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
        final GroupPane pane = groupPanes.get(entry.groupId());
        if (pane != null && expanded && entry.id().equals(pane.activeTabId) && pane.hasMountedContent()) {
            return;
        }
        final TabEntry previous =
                pane != null && expanded && pane.hasMountedContent() ? findTabById(pane.activeTabId) : null;
        if (previous != null && !previous.equals(entry)) {
            previous.trigger().run();
        }
        recordActiveTabId(entry.id());
        entry.trigger().run();
    }

    private void rebuildTabBar() {
        final Map<String, List<TabEntry>> grouped = new LinkedHashMap<>();
        for (final TabEntry entry : tabs) {
            grouped.computeIfAbsent(entry.groupId(), ignored -> new ArrayList<>())
                    .add(entry);
        }

        final Map<String, GroupPane> nextPanes = new LinkedHashMap<>();
        final Color borderColor = resolveBorderColor();
        for (final Map.Entry<String, List<TabEntry>> groupEntry : grouped.entrySet()) {
            final String groupId = groupEntry.getKey();
            GroupPane pane = groupPanes.get(groupId);
            if (pane == null) {
                pane = new GroupPane(groupId, borderColor);
            }
            pane.tabBar.removeAll();
            pane.tabButtons.clear();
            for (final TabEntry entry : groupEntry.getValue()) {
                final JButton tab = new JButton(entry.title());
                tab.setFocusable(false);
                tab.setMargin(new Insets(TAB_PAD_Y, TAB_PAD_X, TAB_PAD_Y, TAB_PAD_X));
                tab.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                tab.addActionListener(ignored -> {
                    if (suppressNextTabClick) {
                        suppressNextTabClick = false;
                        return;
                    }
                    activateTab(entry);
                });
                installTabDrag(tab, entry);
                pane.tabButtons.put(entry.id(), tab);
                pane.tabBar.add(tab);
            }
            pane.tabBar.revalidate();
            pane.tabBar.repaint();
            nextPanes.put(groupId, pane);
        }

        groupPanes.clear();
        groupPanes.putAll(nextPanes);
        updateTabStyles();
        rebuildGroupLayout();
    }

    private void rebuildGroupLayout() {
        expandedGroupsContainer.removeAll();
        final List<GroupPane> panes = new ArrayList<>(groupPanes.values());
        if (panes.size() == 1) {
            expandedGroupsContainer.add(panes.get(0).root, BorderLayout.CENTER);
        } else if (panes.size() >= 2) {
            expandedGroupsContainer.add(buildGroupSplitChain(panes, 0), BorderLayout.CENTER);
        }
        expandedGroupsContainer.revalidate();
        expandedGroupsContainer.repaint();
    }

    private JComponent buildGroupSplitChain(final List<GroupPane> panes, final int index) {
        final GroupPane current = panes.get(index);
        if (index == panes.size() - 1) {
            return current.root;
        }
        final JComponent tail = buildGroupSplitChain(panes, index + 1);
        final JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, true, current.root, tail);
        split.setBorder(null);
        split.setDividerSize(GROUP_SPLITTER_SIZE);
        final double defaultWeight = 1.0 / (panes.size() - index);
        final OptionalDouble savedRatio = layoutStore.readSplitRatio(current.groupId);
        final double initialRatio = savedRatio.orElse(defaultWeight);
        split.setResizeWeight(initialRatio);
        final AtomicBoolean initialApplied = new AtomicBoolean(false);
        split.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(final ComponentEvent event) {
                if (split.getHeight() > GROUP_SPLITTER_SIZE && initialApplied.compareAndSet(false, true)) {
                    split.setDividerLocation(initialRatio);
                }
            }
        });
        if (split.getUI() instanceof BasicSplitPaneUI basicUi) {
            basicUi.getDivider().addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(final MouseEvent event) {
                    persistSplitRatio(current.groupId, split);
                }
            });
        }
        return split;
    }

    private void persistSplitRatio(final String groupId, final JSplitPane split) {
        final int available = split.getHeight() - split.getDividerSize();
        if (available <= 0) {
            return;
        }
        final double ratio = (double) split.getDividerLocation() / available;
        layoutStore.writeSplitRatio(groupId, ratio);
    }

    private void installTabDrag(final JButton tab, final TabEntry entry) {
        final MouseAdapter drag = new MouseAdapter() {
            private Point pressScreen;
            private boolean dragging;

            @Override
            public void mousePressed(final MouseEvent event) {
                if (!expanded || !SwingUtilities.isLeftMouseButton(event)) {
                    pressScreen = null;
                    dragging = false;
                    return;
                }
                pressScreen = event.getLocationOnScreen();
                dragging = false;
            }

            @Override
            public void mouseDragged(final MouseEvent event) {
                if (!expanded || pressScreen == null) {
                    return;
                }
                final Point screen = event.getLocationOnScreen();
                if (!dragging) {
                    final int dx = screen.x - pressScreen.x;
                    final int dy = screen.y - pressScreen.y;
                    if (Math.hypot(dx, dy) < TAB_DRAG_THRESHOLD_PX) {
                        return;
                    }
                    dragging = true;
                    expandedPane.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                }
                updateTabDropHighlight(resolveDropTarget(entry, screen));
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                if (dragging) {
                    suppressNextTabClick = true;
                    final DropTarget target = resolveDropTarget(entry, event.getLocationOnScreen());
                    clearTabDropHighlight();
                    expandedPane.setCursor(Cursor.getDefaultCursor());
                    dragging = false;
                    pressScreen = null;
                    if (target != null) {
                        moveTabToGroup(entry.id(), target.targetGroupId());
                    }
                    return;
                }
                pressScreen = null;
            }
        };
        tab.addMouseListener(drag);
        tab.addMouseMotionListener(drag);
    }

    private DropTarget resolveDropTarget(final TabEntry dragged, final Point screenPoint) {
        if (!expandedGroupsContainer.isShowing()) {
            return null;
        }
        final Point containerPoint = new Point(screenPoint);
        SwingUtilities.convertPointFromScreen(containerPoint, expandedGroupsContainer);
        if (containerPoint.x < 0
                || containerPoint.y < 0
                || containerPoint.x > expandedGroupsContainer.getWidth()
                || containerPoint.y > expandedGroupsContainer.getHeight()) {
            return null;
        }
        final List<GroupPane> panes = new ArrayList<>(groupPanes.values());
        for (int index = 0; index < panes.size(); index++) {
            final GroupPane pane = panes.get(index);
            if (!pane.root.isShowing()) {
                continue;
            }
            final Point local = new Point(screenPoint);
            SwingUtilities.convertPointFromScreen(local, pane.root);
            if (local.x >= 0 && local.y >= 0 && local.x <= pane.root.getWidth() && local.y <= pane.root.getHeight()) {
                final boolean isLast = index == panes.size() - 1;
                if (isLast
                        && local.y >= pane.root.getHeight() - NEW_GROUP_DROP_ZONE_PX
                        && panes.size() < MAX_GROUPS
                        && countTabsInGroup(dragged.groupId()) >= 2) {
                    return new DropTarget(allocateNewGroupId(), pane, true);
                }
                if (!pane.groupId.equals(dragged.groupId())) {
                    return new DropTarget(pane.groupId, pane, false);
                }
                return null;
            }
        }
        return null;
    }

    private int countTabsInGroup(final String groupId) {
        int count = 0;
        for (final TabEntry entry : tabs) {
            if (entry.groupId().equals(groupId)) {
                count++;
            }
        }
        return count;
    }

    private String allocateNewGroupId() {
        for (int number = 2; number <= MAX_GROUPS; number++) {
            final String candidate = GROUP_ID_PREFIX + number;
            if (!groupPanes.containsKey(candidate)) {
                return candidate;
            }
        }
        return GROUP_ID_PREFIX + MAX_GROUPS;
    }

    private void updateTabDropHighlight(final DropTarget target) {
        final GroupPane nextPane = target == null ? null : target.pane();
        final boolean nextBottom = target != null && target.bottomSplit();
        if (highlightedDropPane == nextPane && highlightedBottomSplit == nextBottom) {
            return;
        }
        clearTabDropHighlight();
        if (nextPane == null) {
            return;
        }
        highlightedDropPane = nextPane;
        highlightedBottomSplit = nextBottom;
        final Color accent = resolveAccentColor();
        if (nextBottom) {
            nextPane.root.setBorder(BorderFactory.createMatteBorder(0, 0, 3, 0, accent));
            nextPane.root.repaint();
        } else {
            nextPane.tabBar.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(accent, 2),
                    BorderFactory.createEmptyBorder(TAB_GAP - 1, TAB_GAP - 1, TAB_GAP - 1, TAB_GAP - 1)));
            nextPane.tabBar.repaint();
        }
    }

    private void clearTabDropHighlight() {
        if (highlightedDropPane == null) {
            return;
        }
        final GroupPane pane = highlightedDropPane;
        highlightedDropPane = null;
        highlightedBottomSplit = false;
        pane.root.setBorder(null);
        pane.tabBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, resolveBorderColor()),
                BorderFactory.createEmptyBorder(TAB_GAP, TAB_GAP, TAB_GAP, TAB_GAP)));
        pane.root.repaint();
        pane.tabBar.repaint();
    }

    private void updateTabStyles() {
        final Color borderColor = resolveBorderColor();
        final Color accentColor = resolveAccentColor();
        final Color selectedBg = UIManager.getColor(SELECTION_BG_KEY);
        final Color panelBg = UIManager.getColor(PANEL_BG_KEY);
        for (final GroupPane pane : groupPanes.values()) {
            for (final Map.Entry<String, JButton> item : pane.tabButtons.entrySet()) {
                final boolean active = item.getKey().equals(pane.activeTabId);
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
            private boolean widthChanged;

            @Override
            public void mousePressed(final MouseEvent event) {
                final Point screen = event.getLocationOnScreen();
                startScreenX = screen.x;
                startWidth = expandedWidth;
                widthChanged = false;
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
                    widthChanged = true;
                    applyWidth(expandedWidth);
                    for (final GroupPane pane : groupPanes.values()) {
                        pane.tabBar.revalidate();
                        pane.tabBar.repaint();
                    }
                }
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                if (widthChanged) {
                    widthChanged = false;
                    layoutStore.writeExpandedWidth(expandedWidth);
                }
            }
        };
        handle.addMouseListener(drag);
        handle.addMouseMotionListener(drag);
        return handle;
    }

    private void setWidthMetrics(final int width) {
        setMinimumSize(new Dimension(width, MIN_HEIGHT));
        setPreferredSize(new Dimension(width, PREFERRED_HEIGHT));
        setMaximumSize(new Dimension(width, Integer.MAX_VALUE));
    }

    private void applyWidth(final int width) {
        setWidthMetrics(width);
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

package dev.turboism.ui.partstree;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObject;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectAction;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import dev.turboism.ui.panel.SwingPanelViewRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;

/**
 * Fail-closed static ingress connecting Parts tree host hooks and renderers to the active
 * {@link PartsTreeCustomObjectCoordinator}.
 */
public final class NativePartsTreeCustomObjectBridge {

    private static final Color ACTIVE_TINT = new Color(0x63, 0xB3, 0xED);
    private static final Color PAUSED_TINT = new Color(0xA0, 0xAE, 0xC0);
    private static final Color WARNING_TINT = new Color(0xF6, 0xAD, 0x55);
    private static final Color ERROR_TINT = new Color(0xFC, 0x81, 0x81);
    private static final int ZERO_COMPONENTS = 0;
    private static final int INSPECTOR_PADDING_PX = 8;
    private static final int INSPECTOR_SCROLL_UNIT_PX = 20;
    private static final int INSPECTOR_SCROLL_BLOCK_PX = 80;

    private static final AtomicReference<PartsTreeCustomObjectCoordinator> COORDINATOR = new AtomicReference<>();

    private NativePartsTreeCustomObjectBridge() {}

    /**
     * Installs the active session coordinator.
     *
     * @param coordinator session-owned coordinator
     * @return handle restoring the bridge on close
     */
    public static AutoCloseable install(final PartsTreeCustomObjectCoordinator coordinator) {
        final PartsTreeCustomObjectCoordinator required = Objects.requireNonNull(coordinator, "coordinator");
        COORDINATOR.set(required);
        return () -> COORDINATOR.compareAndSet(required, null);
    }

    /** Clears any bound coordinator. */
    public static void uninstall() {
        COORDINATOR.set(null);
    }

    /**
     * Returns the active mutation revision, or {@code 0L} when no coordinator is installed.
     *
     * @return the revision
     */
    public static long revision() {
        final PartsTreeCustomObjectCoordinator coordinator = COORDINATOR.get();
        return coordinator == null ? 0L : coordinator.revision();
    }

    /**
     * Returns whether a coordinator is installed and owns at least one synthetic object.
     *
     * @return {@code true} when at least one synthetic custom object is registered
     */
    public static boolean hasAnyObjects() {
        final PartsTreeCustomObjectCoordinator coordinator = COORDINATOR.get();
        return coordinator != null && coordinator.hasAnyObjects();
    }

    /**
     * Returns all synthetic entries registered for {@code modelGuid}.
     *
     * @param modelGuid active model GUID
     * @return immutable list of entries, empty when unbound or absent
     */
    public static List<PartsTreeSyntheticEntry> entriesForModel(final String modelGuid) {
        final PartsTreeCustomObjectCoordinator coordinator = COORDINATOR.get();
        if (coordinator == null || modelGuid == null || modelGuid.isBlank()) {
            return List.of();
        }
        return coordinator.entriesForModel(modelGuid);
    }

    /**
     * Resolves the freshest snapshot of one synthetic custom object.
     *
     * @param pluginId owning plugin identifier
     * @param modelGuid owning model GUID
     * @param objectId custom object identifier within the model
     * @return matching live entry when still registered
     */
    public static Optional<PartsTreeSyntheticEntry> findEntry(
            final String pluginId, final String modelGuid, final String objectId) {
        final PartsTreeCustomObjectCoordinator coordinator = COORDINATOR.get();
        if (coordinator == null) {
            return Optional.empty();
        }
        return coordinator.findEntry(pluginId, modelGuid, objectId);
    }

    /**
     * Builds and renders the optional Inspector palette Swing panel for {@code entry}.
     *
     * @param entry selected synthetic custom object entry
     * @param afterActionCallback invoked on the EDT after an Inspector control action completes
     * @return rendered scrollable Swing panel, or {@code null} when the type provides no Inspector UI
     */
    public static JComponent buildInspectorComponent(
            final PartsTreeSyntheticEntry entry, final Runnable afterActionCallback) {
        if (entry == null) {
            return null;
        }
        final Optional<PanelView> view;
        try {
            view = entry.type().handler().buildInspectorView(entry.object());
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
        if (view == null || view.isEmpty()) {
            return null;
        }
        final JComponent rendered;
        try {
            rendered = SwingPanelViewRenderer.render(view.get(), (actionId, event) -> {
                final PartsTreeSyntheticEntry latest = findEntry(
                                entry.pluginId(),
                                entry.object().modelGuid(),
                                entry.object().objectId())
                        .orElse(entry);
                dispatchInspectorAction(latest, actionId, event == null ? Optional.empty() : event);
                if (afterActionCallback != null) {
                    SwingUtilities.invokeLater(afterActionCallback);
                }
            });
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
        return new InspectorViewportWrapper(rendered);
    }

    /**
     * Safely dispatches an Inspector palette control event to the custom object handler.
     *
     * @param entry the entry
     * @param actionId the action id
     * @param event the event
     */
    public static void dispatchInspectorAction(
            final PartsTreeSyntheticEntry entry, final String actionId, final Optional<UiActionEvent> event) {
        if (entry == null || actionId == null) {
            return;
        }
        try {
            entry.type()
                    .handler()
                    .onInspectorAction(entry.object(), actionId, event == null ? Optional.empty() : event);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /** Top-anchored width-tracking Swing container suitable for Cubism's Inspector {@code JScrollPane}. */
    private static final class InspectorViewportWrapper extends JPanel implements Scrollable {

        private InspectorViewportWrapper(final JComponent content) {
            super(new BorderLayout());
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(
                    INSPECTOR_PADDING_PX, INSPECTOR_PADDING_PX, INSPECTOR_PADDING_PX, INSPECTOR_PADDING_PX));
            add(content, BorderLayout.NORTH);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(final Rectangle visibleRect, final int orientation, final int direction) {
            return INSPECTOR_SCROLL_UNIT_PX;
        }

        @Override
        public int getScrollableBlockIncrement(
                final Rectangle visibleRect, final int orientation, final int direction) {
            return INSPECTOR_SCROLL_BLOCK_PX;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    /**
     * Styles a Parts tree cell renderer component when its node carries a synthetic entry.
     *
     * @param component rendered row component from the host tree cell renderer
     * @param userObject tree node {@code userObject} payload
     * @return {@code true} when {@code userObject} was a synthetic entry and styled
     */
    public static boolean styleSyntheticRow(final Component component, final Object userObject) {
        if (!(userObject instanceof PartsTreeSyntheticEntry entry) || component == null) {
            return false;
        }
        if (!SwingUtilities.isEventDispatchThread()) {
            return true;
        }
        try {
            final JLabel label = extractLabel(component);
            if (label != null) {
                label.setText(entry.formattedLabel());
                final Icon icon = entry.icon();
                if (icon != null) {
                    label.setIcon(icon);
                }
                final Color tint = tintFor(entry.object().status());
                if (tint != null) {
                    label.setForeground(tint);
                }
                final String tooltip = entry.object().tooltip();
                label.setToolTipText(tooltip.isEmpty() ? null : tooltip);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return true;
    }

    /**
     * Displays the declarative context menu for a synthetic custom object.
     *
     * @param invoker Swing component anchoring the popup menu
     * @param x horizontal anchor coordinate relative to {@code invoker}
     * @param y vertical anchor coordinate relative to {@code invoker}
     * @param entry synthetic custom object entry
     */
    public static void showContextMenu(
            final Component invoker, final int x, final int y, final PartsTreeSyntheticEntry entry) {
        if (invoker == null || entry == null) {
            return;
        }
        final List<PartsTreeCustomObjectAction> actions = entry.type().actions();
        if (actions.isEmpty()) {
            return;
        }
        final JPopupMenu popup = new JPopupMenu();
        final PartsTreeCustomObject object = entry.object();
        boolean addedItem = false;
        for (final PartsTreeCustomObjectAction action : actions) {
            final boolean visible;
            try {
                visible = action.visibleWhen().test(object);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                continue;
            }
            if (!visible) {
                continue;
            }
            if (action.separatorBefore() && addedItem) {
                popup.addSeparator();
            }
            final JMenuItem item = new JMenuItem(action.label());
            boolean enabled = true;
            try {
                enabled = action.enabledWhen().test(object);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                enabled = false;
            }
            item.setEnabled(enabled);
            item.addActionListener(ignored -> dispatchAction(entry, action.id()));
            popup.add(item);
            addedItem = true;
        }
        if (addedItem) {
            popup.show(invoker, x, y);
        }
    }

    /**
     * Safely dispatches single-click selection to the custom object handler.
     *
     * @param entry the entry
     */
    public static void dispatchSelected(final PartsTreeSyntheticEntry entry) {
        if (entry == null) {
            return;
        }
        try {
            entry.type().handler().onSelected(entry.object());
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Safely dispatches double-click or Enter activation to the custom object handler.
     *
     * @param entry the entry
     */
    public static void dispatchActivated(final PartsTreeSyntheticEntry entry) {
        if (entry == null) {
            return;
        }
        try {
            entry.type().handler().onActivated(entry.object());
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Safely dispatches a context-menu action invocation to the custom object handler.
     *
     * @param entry the entry
     * @param actionId the action id
     */
    public static void dispatchAction(final PartsTreeSyntheticEntry entry, final String actionId) {
        if (entry == null || actionId == null) {
            return;
        }
        try {
            entry.type().handler().onAction(entry.object(), actionId);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Safely dispatches keyboard Delete requests to the custom object handler.
     *
     * @param entry the entry
     */
    public static void dispatchDeleteRequested(final PartsTreeSyntheticEntry entry) {
        if (entry == null) {
            return;
        }
        try {
            entry.type().handler().onDeleteRequested(entry.object());
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Safely dispatches drag-and-drop reparent requests to the custom object handler.
     *
     * @param entry the entry
     * @param targetPartId the target part id
     */
    public static void dispatchReparentRequested(
            final PartsTreeSyntheticEntry entry, final Optional<PartId> targetPartId) {
        if (entry == null || targetPartId == null) {
            return;
        }
        try {
            entry.type().handler().onReparentRequested(entry.object(), targetPartId);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Safely dispatches eye-column clicks to the custom object handler.
     *
     * @param entry the entry
     * @param visible whether visible is enabled
     */
    public static void dispatchVisibilityToggled(final PartsTreeSyntheticEntry entry, final boolean visible) {
        if (entry == null) {
            return;
        }
        try {
            entry.type().handler().onVisibilityToggled(entry.object(), visible);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Safely dispatches lock-column clicks to the custom object handler.
     *
     * @param entry the entry
     * @param locked whether locked is enabled
     */
    public static void dispatchLockToggled(final PartsTreeSyntheticEntry entry, final boolean locked) {
        if (entry == null) {
            return;
        }
        try {
            entry.type().handler().onLockToggled(entry.object(), locked);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static JLabel extractLabel(final Component component) {
        if (component instanceof JLabel label) {
            return label;
        }
        if (component instanceof Container container && container.getComponentCount() > ZERO_COMPONENTS) {
            final Component first = container.getComponent(0);
            if (first instanceof JLabel label) {
                return label;
            }
        }
        return null;
    }

    private static Color tintFor(final PartsTreeCustomObjectStatus status) {
        return switch (status) {
            case ACTIVE -> ACTIVE_TINT;
            case PAUSED -> PAUSED_TINT;
            case WARNING -> WARNING_TINT;
            case ERROR -> ERROR_TINT;
        };
    }
}

package dev.turboism.ui.customtree;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.ui.host.EdtDispatch;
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
import java.util.function.BiConsumer;
import java.util.function.Function;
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
 * Shared fail-closed native bridge support connecting host tree hooks and Swing renderers to an
 * active {@link CustomTreeObjectCoordinator}.
 *
 * @param <T> custom object type definition
 * @param <O> custom object snapshot
 * @param <E> synthetic row entry payload
 */
public final class NativeCustomTreeBridgeSupport<T, O, E extends CustomTreeSyntheticEntrySupport<T, O>> {

    private static final int ZERO_COMPONENTS = 0;
    private static final int INSPECTOR_PADDING_PX = 8;
    private static final int INSPECTOR_SCROLL_UNIT_PX = 20;
    private static final int INSPECTOR_SCROLL_BLOCK_PX = 80;

    private final Class<E> entryType;
    private final CustomTreeObjectDescriptor<T, O, E> descriptor;
    private final Function<Component, JLabel> labelExtractor;
    private final AtomicReference<CustomTreeObjectCoordinator<T, O, E>> coordinatorRef = new AtomicReference<>();

    /**
     * Creates a native bridge support instance.
     *
     * @param entryType concrete synthetic entry class
     * @param descriptor descriptor adapting SDK types and entries
     * @param labelExtractor strategy extracting the text {@link JLabel} from a renderer component
     */
    public NativeCustomTreeBridgeSupport(
            final Class<E> entryType,
            final CustomTreeObjectDescriptor<T, O, E> descriptor,
            final Function<Component, JLabel> labelExtractor) {
        this.entryType = Objects.requireNonNull(entryType, "entryType");
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.labelExtractor = Objects.requireNonNull(labelExtractor, "labelExtractor");
    }

    /**
     * Installs the active session coordinator.
     *
     * @param coordinator session coordinator
     * @return handle restoring the bridge on close
     */
    public AutoCloseable install(final CustomTreeObjectCoordinator<T, O, E> coordinator) {
        final CustomTreeObjectCoordinator<T, O, E> required = Objects.requireNonNull(coordinator, "coordinator");
        coordinatorRef.set(required);
        return () -> coordinatorRef.compareAndSet(required, null);
    }

    /** Clears any bound coordinator. */
    public void uninstall() {
        coordinatorRef.set(null);
    }

    /**
     * Returns the active mutation revision counter.
     *
     * @return active mutation revision counter, or {@code 0L} when unbound
     */
    public long revision() {
        final CustomTreeObjectCoordinator<T, O, E> coordinator = coordinatorRef.get();
        return coordinator == null ? 0L : coordinator.revision();
    }

    /**
     * Returns whether a coordinator is bound and owns at least one synthetic object.
     *
     * @return {@code true} when at least one synthetic object is registered
     */
    public boolean hasAnyObjects() {
        final CustomTreeObjectCoordinator<T, O, E> coordinator = coordinatorRef.get();
        return coordinator != null && coordinator.hasAnyObjects();
    }

    /**
     * Returns all synthetic entries registered for {@code modelGuid}.
     *
     * @param modelGuid active model GUID
     * @return immutable list of entries
     */
    public List<E> entriesForModel(final String modelGuid) {
        final CustomTreeObjectCoordinator<T, O, E> coordinator = coordinatorRef.get();
        if (coordinator == null || modelGuid == null || modelGuid.isBlank()) {
            return List.of();
        }
        return coordinator.entriesForModel(modelGuid);
    }

    /**
     * Resolves the freshest snapshot of one synthetic custom object.
     *
     * @param pluginId plugin ID
     * @param modelGuid model GUID
     * @param objectId object ID
     * @return matching live entry
     */
    public Optional<E> findEntry(final String pluginId, final String modelGuid, final String objectId) {
        final CustomTreeObjectCoordinator<T, O, E> coordinator = coordinatorRef.get();
        return coordinator == null ? Optional.empty() : coordinator.findEntry(pluginId, modelGuid, objectId);
    }

    /**
     * Builds and renders the optional Inspector palette Swing panel for {@code entry}.
     *
     * @param entry selected entry
     * @param afterActionCallback post-action EDT callback
     * @return scrollable panel or {@code null}
     */
    public JComponent buildInspectorComponent(final E entry, final Runnable afterActionCallback) {
        if (entry == null) {
            return null;
        }
        final Optional<PanelView> view;
        try {
            view = descriptor.buildInspectorView(entry);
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
                final O object = entry.object();
                final E latest = findEntry(
                                entry.pluginId(), descriptor.modelGuidOf(object), descriptor.objectIdOf(object))
                        .orElse(entry);
                dispatchInspectorAction(latest, actionId, event == null ? Optional.empty() : event);
                if (afterActionCallback != null) {
                    EdtDispatch.postDeferred("native-custom-tree-bridge-support", afterActionCallback);
                }
            });
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
        return new InspectorViewportWrapper(rendered);
    }

    /**
     * Safely dispatches an Inspector palette control event.
     *
     * @param entry entry
     * @param actionId action ID
     * @param event optional payload
     */
    public void dispatchInspectorAction(final E entry, final String actionId, final Optional<UiActionEvent> event) {
        if (entry != null && actionId != null) {
            dispatchSafely(
                    () -> descriptor.onInspectorAction(entry, actionId, event == null ? Optional.empty() : event));
        }
    }

    /**
     * Styles a tree cell renderer component when its node carries a synthetic entry.
     *
     * @param component rendered row component
     * @param userObject node userObject
     * @return {@code true} if synthetic
     */
    public boolean styleSyntheticRow(final Component component, final Object userObject) {
        if (!entryType.isInstance(userObject) || component == null) {
            return false;
        }
        if (!SwingUtilities.isEventDispatchThread()) {
            return true;
        }
        final E entry = entryType.cast(userObject);
        try {
            final JLabel label = labelExtractor.apply(component);
            if (label != null) {
                label.setText(entry.formattedLabel());
                final Icon icon = entry.icon();
                if (icon != null) {
                    label.setIcon(icon);
                }
                final O object = entry.object();
                final Color tint = CustomTreeSyntheticEntrySupport.tintFor(descriptor.statusToneOf(object));
                if (tint != null) {
                    label.setForeground(tint);
                }
                final String tooltip = descriptor.tooltipOf(object);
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
     * @param invoker anchor component
     * @param x horizontal offset
     * @param y vertical offset
     * @param entry synthetic entry
     */
    public void showContextMenu(final Component invoker, final int x, final int y, final E entry) {
        if (invoker == null || entry == null) {
            return;
        }
        final JPopupMenu popup = buildContextMenu(entry);
        if (popup != null) {
            popup.show(invoker, x, y);
        }
    }

    /**
     * Builds the declarative context menu for {@code entry}.
     *
     * @param entry synthetic entry
     * @return populated popup menu, or {@code null} when no items are visible
     */
    public JPopupMenu buildContextMenu(final E entry) {
        if (entry == null) {
            return null;
        }
        final List<CustomTreeObjectDescriptor.MenuAction<O>> actions = descriptor.actionsOf(entry.type());
        if (actions.isEmpty()) {
            return null;
        }
        final JPopupMenu popup = new JPopupMenu();
        final O object = entry.object();
        boolean addedItem = false;
        for (final CustomTreeObjectDescriptor.MenuAction<O> action : actions) {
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
        return addedItem ? popup : null;
    }

    /**
     * Safely dispatches single-click selection.
     *
     * @param entry synthetic entry
     */
    public void dispatchSelected(final E entry) {
        if (entry != null) {
            dispatchSafely(() -> descriptor.onSelected(entry));
        }
    }

    /**
     * Safely dispatches double-click or Enter activation.
     *
     * @param entry synthetic entry
     */
    public void dispatchActivated(final E entry) {
        if (entry != null) {
            dispatchSafely(() -> descriptor.onActivated(entry));
        }
    }

    /**
     * Safely dispatches a context-menu action invocation.
     *
     * @param entry synthetic entry
     * @param actionId invoked action ID
     */
    public void dispatchAction(final E entry, final String actionId) {
        if (entry != null && actionId != null) {
            dispatchSafely(() -> descriptor.onAction(entry, actionId));
        }
    }

    /**
     * Safely dispatches keyboard Delete requests.
     *
     * @param entry synthetic entry
     */
    public void dispatchDeleteRequested(final E entry) {
        if (entry != null) {
            dispatchSafely(() -> descriptor.onDeleteRequested(entry));
        }
    }

    /**
     * Safely dispatches drag-and-drop reparent requests.
     *
     * @param <P> parent target type
     * @param entry entry
     * @param target parent target
     * @param reparentHandler callback
     */
    public <P> void dispatchReparentRequested(final E entry, final P target, final BiConsumer<E, P> reparentHandler) {
        if (entry != null && target != null) {
            dispatchSafely(() -> reparentHandler.accept(entry, target));
        }
    }

    /**
     * Safely dispatches a callback requiring a non-blank string target identifier.
     *
     * @param entry entry
     * @param targetId non-blank target ID
     * @param handler callback
     */
    public void dispatchNonBlankTarget(final E entry, final String targetId, final BiConsumer<E, String> handler) {
        if (entry != null && targetId != null && !targetId.isBlank()) {
            dispatchSafely(() -> handler.accept(entry, targetId));
        }
    }

    /**
     * Safely dispatches eye-column visibility toggles.
     *
     * @param entry synthetic entry
     * @param visible requested visibility
     */
    public void dispatchVisibilityToggled(final E entry, final boolean visible) {
        if (entry != null) {
            dispatchSafely(() -> descriptor.onVisibilityToggled(entry, visible));
        }
    }

    /**
     * Safely dispatches lock-column toggles.
     *
     * @param entry synthetic entry
     * @param locked requested lock state
     */
    public void dispatchLockToggled(final E entry, final boolean locked) {
        if (entry != null) {
            dispatchSafely(() -> descriptor.onLockToggled(entry, locked));
        }
    }

    /**
     * Extracts the first non-empty {@link JLabel}, or the first child {@link JLabel}.
     *
     * @param component rendered row component
     * @return extracted label, or {@code null}
     */
    public static JLabel extractFirstNonEmptyLabel(final Component component) {
        if (component instanceof JLabel label) {
            return label;
        }
        if (component instanceof Container container && container.getComponentCount() > ZERO_COMPONENTS) {
            JLabel firstLabel = null;
            for (int i = 0; i < container.getComponentCount(); i++) {
                if (container.getComponent(i) instanceof JLabel label) {
                    if (firstLabel == null) {
                        firstLabel = label;
                    }
                    final String text = label.getText();
                    if (text != null && !text.isEmpty()) {
                        return label;
                    }
                }
            }
            return firstLabel;
        }
        return null;
    }

    /**
     * Extracts a direct {@link JLabel} or the first child {@link JLabel}.
     *
     * @param component rendered row component
     * @return extracted label, or {@code null}
     */
    public static JLabel extractFirstLabel(final Component component) {
        if (component instanceof JLabel label) {
            return label;
        }
        if (component instanceof Container container
                && container.getComponentCount() > ZERO_COMPONENTS
                && container.getComponent(0) instanceof JLabel label) {
            return label;
        }
        return null;
    }

    private static void dispatchSafely(final Runnable action) {
        try {
            action.run();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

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
}

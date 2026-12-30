package dev.turboism.ui.toolbar;

import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.net.URL;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JPanel;

/**
 * Exact-version horizontal tool-strip operations restricted to verified aliases.
 *
 * <p>The strip is a Swing panel attached above or below the modeling canvas
 * container (the vertical parent that stacks the canvas and its bottom bar). Supports both
 * icon-button strips ({@link HorizontalToolbarContribution}) and declarative {@code PanelView}
 * strips ({@link HorizontalPanelContribution}) with in-place diff updates.</p>
 */
public final class VerifiedHorizontalToolbarHostOperations implements HorizontalToolbarHostOperations {

    private static final String APP_INSTANCE = "cubism.ui-main-toolbar.app-controller.instance";
    private static final String APP_MAIN_FRAME = "cubism.ui-main-toolbar.app-controller.main-frame";
    private static final String MAIN_FRAME_VIEW = "cubism.ui-main-toolbar.main-frame.view";
    private static final String MAIN_CONTAINER = "cubism.ui-main-toolbar.main-frame-view.main-container";
    private static final String WIDGET_JCOMPONENT = "cubism.ui-main-toolbar.widget.jcomponent";
    private static final String WIDGET_SET_NAME = "cubism.ui-main-toolbar.widget.set-name";
    private static final String WIDGET_SET_TOOLTIP = "cubism.ui-main-toolbar.widget.set-tooltip";
    private static final String WIDGET_SET_PREF_WIDTH = "cubism.ui-main-toolbar.widget.set-pref-width";
    private static final String WIDGET_SET_PREF_HEIGHT = "cubism.ui-main-toolbar.widget.set-pref-height";
    private static final String ICON_BUTTON_CREATE = "cubism.ui-main-toolbar.icon-button.create";

    private static final int STRIP_HEIGHT = 32;
    private static final int PANEL_STRIP_HEIGHT = 28;
    private static final int BUTTON_SIZE = 28;
    private static final BiFunction<UiIconRef, Boolean, Optional<Icon>> EMPTY_ICON_RESOLVER =
            (reference, disabled) -> Optional.empty();

    private final VerifiedMemberResolver resolver;
    private final EditorUiPluginResourceRegistry resources;
    private final BiFunction<UiIconRef, Boolean, Optional<Icon>> nativeIconResolver;
    private final HorizontalPanelViewAdapter panelAdapter;

    /**
     * Creates a new {@code VerifiedHorizontalToolbarHostOperations} instance.
     *
     * @param resolver the resolver
     * @param resources the resources
     */
    public VerifiedHorizontalToolbarHostOperations(
            final VerifiedMemberResolver resolver, final EditorUiPluginResourceRegistry resources) {
        this(resolver, resources, EMPTY_ICON_RESOLVER, null);
    }

    /**
     * Creates a new {@code VerifiedHorizontalToolbarHostOperations} instance with a native icon
     * resolver and optional {@code PanelView} adapter for declarative horizontal strips.
     *
     * @param resolver the resolver
     * @param resources the resources
     * @param nativeIconResolver non-blocking typed icon resolver
     * @param panelAdapter optional adapter for embedded {@code PanelView} fragments
     */
    public VerifiedHorizontalToolbarHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiPluginResourceRegistry resources,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> nativeIconResolver,
            final HorizontalPanelViewAdapter panelAdapter) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.nativeIconResolver = Objects.requireNonNull(nativeIconResolver, "nativeIconResolver");
        this.panelAdapter = panelAdapter;
    }

    @Override
    public Registration attach(final HorizontalToolbarContributionDescriptor descriptor, final Consumer<String> click) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(click, "click");
        return attach(descriptor, (actionId, ignored) -> click.accept(actionId));
    }

    @Override
    public Registration attach(
            final HorizontalToolbarContributionDescriptor descriptor,
            final BiConsumer<String, Optional<UiActionEvent>> action) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(action, "action");
        if (descriptor.isPanel()) {
            return onEdt(() -> installPanelStrip(descriptor, action));
        }
        return onEdt(() -> installButtonStrip(descriptor, actionId -> action.accept(actionId, Optional.empty())));
    }

    private JComponent resolveCanvasHost() {
        final Object mainContainer = resolver.readField(
                MAIN_CONTAINER,
                resolver.invoke(MAIN_FRAME_VIEW, resolver.invoke(APP_MAIN_FRAME, resolver.invokeStatic(APP_INSTANCE))));
        final JComponent root = jComponent(mainContainer);
        final JComponent canvas = VerifiedVerticalToolbarHostOperations.canvasContainer(root);
        final JComponent host = canvas == null ? null : VerifiedVerticalToolbarHostOperations.canvasParent(root);
        if (host == null) {
            throw new IllegalStateException("Cubism canvas host container is unavailable");
        }
        return host;
    }

    private Registration installButtonStrip(
            final HorizontalToolbarContributionDescriptor descriptor, final Consumer<String> click) {
        final JComponent host = resolveCanvasHost();
        final boolean top = descriptor.side() == HorizontalToolbarContribution.HorizontalSide.TOP;
        final String stripId = "turboism:" + descriptor.pluginId() + ":" + descriptor.contributionId();
        final JPanel strip = new JPanel();
        strip.setLayout(new BoxLayout(strip, BoxLayout.X_AXIS));
        strip.setName(stripId);
        strip.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        strip.setMinimumSize(new Dimension(28, STRIP_HEIGHT));
        strip.setPreferredSize(new Dimension(200, STRIP_HEIGHT));
        strip.setMaximumSize(new Dimension(Integer.MAX_VALUE, STRIP_HEIGHT));

        for (final dev.turboism.sdk.ui.VerticalToolbarContribution.ToolButton button :
                descriptor.contribution().buttons()) {
            final Object nativeButton = nativeButton(descriptor.pluginId(), button, stripId + "." + button.id(), click);
            strip.add(jComponent(nativeButton));
            strip.add(Box.createHorizontalStrut(4));
        }

        // TOP: insert before the canvas container; BOTTOM: append after it.
        final int index = top ? 0 : host.getComponentCount();
        host.add(strip, index);
        host.revalidate();
        host.repaint();

        return () -> onEdtEventually(() -> {
            host.remove(strip);
            host.revalidate();
            host.repaint();
        });
    }

    private UpdatableRegistration installPanelStrip(
            final HorizontalToolbarContributionDescriptor descriptor,
            final BiConsumer<String, Optional<UiActionEvent>> action) {
        final JComponent host = resolveCanvasHost();
        final HorizontalPanelContribution panelContribution = descriptor.panelContribution();
        final HorizontalToolbarContribution.HorizontalSide side = panelContribution.side();
        final boolean top = side == HorizontalToolbarContribution.HorizontalSide.TOP;
        final String stripId = "turboism:" + descriptor.pluginId() + ":" + descriptor.contributionId();

        final JPanel strip = new JPanel(new BorderLayout());
        strip.setName(stripId);
        strip.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        strip.setMinimumSize(new Dimension(28, PANEL_STRIP_HEIGHT));
        strip.setPreferredSize(new Dimension(200, PANEL_STRIP_HEIGHT));
        strip.setMaximumSize(new Dimension(Integer.MAX_VALUE, PANEL_STRIP_HEIGHT));

        final JComponent initialContent = SwingHorizontalStripRenderer.render(
                panelContribution.content(), action, nativeIconResolver, panelAdapter);
        strip.add(initialContent, BorderLayout.WEST);
        strip.setVisible(panelContribution.visible());

        final int index = top ? 0 : host.getComponentCount();
        host.add(strip, index);
        host.revalidate();
        host.repaint();

        final AtomicReference<JComponent> renderedRef = new AtomicReference<>(initialContent);
        return new UpdatableRegistration() {
            @Override
            public boolean update(final HorizontalToolbarContributionDescriptor next) {
                if (!next.isPanel() || next.side() != side) {
                    return false;
                }
                return onEdt(() -> {
                    if (strip.getParent() != host) {
                        return false;
                    }
                    final HorizontalPanelContribution updated = next.panelContribution();
                    final JComponent current = renderedRef.get();
                    final JComponent nextComponent = SwingHorizontalStripRenderer.update(
                            current, updated.content(), action, nativeIconResolver, panelAdapter);
                    if (nextComponent != current) {
                        strip.remove(current);
                        strip.add(nextComponent, BorderLayout.WEST);
                        renderedRef.set(nextComponent);
                    }
                    final boolean visibilityChanged = strip.isVisible() != updated.visible();
                    if (visibilityChanged) {
                        strip.setVisible(updated.visible());
                    }
                    strip.revalidate();
                    strip.repaint();
                    if (visibilityChanged) {
                        host.revalidate();
                        host.repaint();
                    }
                    return true;
                });
            }

            @Override
            public void close() {
                onEdtEventually(() -> {
                    host.remove(strip);
                    host.revalidate();
                    host.repaint();
                });
            }
        };
    }

    private Object nativeButton(
            final String pluginId,
            final dev.turboism.sdk.ui.VerticalToolbarContribution.ToolButton button,
            final String nativeId,
            final Consumer<String> click) {
        final Object callback = resolver.createFunctionalConstructorArgumentProxy(ICON_BUTTON_CREATE, 1, ignored -> {
            click.accept(button.actionId());
            return kotlinUnit();
        });
        final Object nativeButton =
                resolver.construct(ICON_BUTTON_CREATE, icon(pluginId, button.iconResourcePath()), callback);
        resolver.invoke(WIDGET_SET_NAME, nativeButton, nativeId);
        resolver.invoke(WIDGET_SET_TOOLTIP, nativeButton, button.tooltipKey());
        resolver.invoke(WIDGET_SET_PREF_WIDTH, nativeButton, BUTTON_SIZE);
        resolver.invoke(WIDGET_SET_PREF_HEIGHT, nativeButton, BUTTON_SIZE);
        return nativeButton;
    }

    private Object kotlinUnit() {
        return HostKotlinInterop.kotlinUnit(resolver.hostClassLoader(), "toolbar callback");
    }

    private JComponent jComponent(final Object widget) {
        final Object value = resolver.invoke(WIDGET_JCOMPONENT, widget);
        if (!(value instanceof JComponent component)) {
            throw new IllegalStateException("Cubism widget JComponent is unavailable");
        }
        return component;
    }

    private Icon icon(final String pluginId, final String resourcePath) {
        final URL url = resources.resource(pluginId, resourcePath).orElse(null);
        if (url == null) {
            throw new IllegalStateException("horizontal-toolbar icon is unavailable: " + pluginId + ":" + resourcePath);
        }
        return new ImageIcon(url);
    }

    private static <T> T onEdt(final Operation<T> operation) {
        return EdtDispatch.call("horizontal-toolbar EDT operation", operation::run);
    }

    /**
     * Idempotent removal work: on acceptance timeout the task stays queued and still runs
     * exactly once when the EDT drains, so a closed contribution is never orphaned.
     */
    private static void onEdtEventually(final Runnable operation) {
        EdtDispatch.runEventually("horizontal-toolbar EDT removal", operation);
    }

    @FunctionalInterface
    private interface Operation<T> {
        T run();
    }
}

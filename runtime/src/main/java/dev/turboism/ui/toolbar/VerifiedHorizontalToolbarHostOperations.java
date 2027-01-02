package dev.turboism.ui.toolbar;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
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
            return VerifiedVerticalToolbarHostOperations.onEdt(
                    "horizontal-toolbar", () -> installPanelStrip(descriptor, action));
        }
        return VerifiedVerticalToolbarHostOperations.onEdt(
                "horizontal-toolbar",
                () -> installButtonStrip(descriptor, actionId -> action.accept(actionId, Optional.empty())));
    }

    private JComponent resolveCanvasHost() {
        final JComponent root;
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
            final Object mainContainer = handles.mainFrameViewMainContainer()
                    .read(handles.mainFrameView()
                            .invoke(handles.appControllerMainFrame()
                                    .invoke(handles.appControllerInstance().invokeStatic())));
            root = VerifiedVerticalToolbarHostOperations.jComponent(handles, mainContainer);
        }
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
            final Object nativeButton = VerifiedVerticalToolbarHostOperations.createNativeIconButton(
                    resolver,
                    icon(descriptor.pluginId(), button.iconResourcePath()),
                    stripId + "." + button.id(),
                    button.tooltipKey(),
                    BUTTON_SIZE,
                    () -> click.accept(button.actionId()));
            strip.add(VerifiedVerticalToolbarHostOperations.jComponent(resolver, nativeButton));
            strip.add(Box.createHorizontalStrut(4));
        }

        // TOP: insert before the canvas container; BOTTOM: append after it.
        final int index = top ? 0 : host.getComponentCount();
        host.add(strip, index);
        host.revalidate();
        host.repaint();

        return () -> VerifiedVerticalToolbarHostOperations.onEdtEventually("horizontal-toolbar", () -> {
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
                return VerifiedVerticalToolbarHostOperations.onEdt("horizontal-toolbar", () -> {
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
                VerifiedVerticalToolbarHostOperations.onEdtEventually("horizontal-toolbar", () -> {
                    host.remove(strip);
                    host.revalidate();
                    host.repaint();
                });
            }
        };
    }

    private Icon icon(final String pluginId, final String resourcePath) {
        final URL url = resources.resource(pluginId, resourcePath).orElse(null);
        if (url == null) {
            throw new IllegalStateException("horizontal-toolbar icon is unavailable: " + pluginId + ":" + resourcePath);
        }
        return new ImageIcon(url);
    }
}

package dev.turboism.ui.toolbar;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.VerticalToolbarContribution;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.HeadlessException;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.CellRendererPane;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.basic.ComboPopup;

/**
 * Exact-version vertical tool-strip operations restricted to verified aliases.
 *
 * <p>The strip is a Swing panel attached to the right edge of the modeling
 * canvas container (the container that holds the OpenGL canvas and the native
 * draw-depth control on its left), so it hugs the canvas instead of the main
 * frame border.</p>
 */
public final class VerifiedVerticalToolbarHostOperations implements VerticalToolbarHostOperations {

    private static final String ICON_BUTTON_CREATE = "cubism.ui-main-toolbar.icon-button.create";

    private static final String GL_CANVAS_TYPE = "com.jogamp.opengl.awt.GLJPanel";
    private static final int STRIP_WIDTH = 32;
    private static final int BUTTON_SIZE = 28;
    private static final int ICON_SIZE = 22;
    private static final int PROJECT_ICON_SIZE = 18;
    private static final String FLYOUT_ANCHOR = "turboism.verticalToolbar.flyoutAnchor";
    private static final String SHARED_RIGHT_STRIP_KEY = "turboism.verticalToolbar.sharedRightStrip";
    private static final String GROUP_CONTRIBUTION_PREFIX = "palette.flyout.group.";
    private static final String DEFAULT_GROUP_CONTRIBUTION = "palette.flyout.group.1";
    private static final String NATIVE_ICON_PREFIX = "native:";
    private static final String BUILTIN_TURBOISM_ICON = "builtin:turboism";
    private static final String TURBOISM_WINDOW_ICON_RESOURCE = "dev/turboism/sdk/ui/window/turboism-window-icon.png";
    private static final String APP_COMPLETE_PACK_METHOD = hostSymbol("cEAppCtrl.getCompletePack");
    private static final String PACK_ALL_DOCS_METHOD = hostSymbol("cECompletePack.getAllDocs");

    private final VerifiedMemberResolver resolver;
    private final EditorUiPluginResourceRegistry resources;
    private final BiFunction<UiIconRef, Boolean, Optional<Icon>> nativeIconResolver;
    private final ProjectFileCompletionSource projectFileLifecycle;
    private final Set<JComponent> installedHosts = ConcurrentHashMap.newKeySet();

    /**
     * Creates a new {@code VerifiedVerticalToolbarHostOperations} instance.
     *
     * @param resolver the resolver
     * @param resources the resources
     */
    public VerifiedVerticalToolbarHostOperations(
            final VerifiedMemberResolver resolver, final EditorUiPluginResourceRegistry resources) {
        this(resolver, resources, (reference, disabled) -> Optional.empty(), null);
    }

    /**
     * Creates a new {@code VerifiedVerticalToolbarHostOperations} instance.
     *
     * @param resolver the resolver
     * @param resources the resources
     * @param nativeIconResolver the native icon resolver
     */
    public VerifiedVerticalToolbarHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiPluginResourceRegistry resources,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> nativeIconResolver) {
        this(resolver, resources, nativeIconResolver, null);
    }

    /**
     * Creates a new {@code VerifiedVerticalToolbarHostOperations} instance.
     *
     * @param resolver the resolver
     * @param resources the resources
     * @param nativeIconResolver the native icon resolver
     * @param projectFileLifecycle the project file lifecycle
     */
    public VerifiedVerticalToolbarHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiPluginResourceRegistry resources,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> nativeIconResolver,
            final ProjectFileCompletionSource projectFileLifecycle) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.nativeIconResolver = Objects.requireNonNull(nativeIconResolver, "nativeIconResolver");
        this.projectFileLifecycle = projectFileLifecycle;
    }

    @Override
    public Registration attach(final VerticalToolbarContributionDescriptor descriptor, final Consumer<String> click) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(click, "click");
        return onEdt("vertical-toolbar", () -> install(descriptor, click));
    }

    @Override
    public Registration onRebuild(final Runnable reconcile) {
        Objects.requireNonNull(reconcile, "reconcile");
        return onEdt("vertical-toolbar", () -> {
            final JComponent[] lastMainRoot = {currentMainRootOrNull()};
            final JComponent[] lastCanvas = {lastMainRoot[0] == null ? null : canvasContainer(lastMainRoot[0])};
            final boolean[] lastDark = {isDarkUi()};
            final boolean[] closed = {false};
            final boolean[] checkQueued = {false};
            final Runnable checkCanvas = () -> {
                checkQueued[0] = false;
                if (closed[0]) {
                    return;
                }
                final JComponent mainRoot = currentMainRootOrNull();
                final JComponent current = mainRoot == null ? null : canvasContainer(mainRoot);
                lastMainRoot[0] = mainRoot;
                final boolean darkNow = isDarkUi();
                final boolean hostChanged = current != null && current != lastCanvas[0];
                final boolean hostDetached =
                        current != null && !installedHosts.isEmpty() && !installedHosts.contains(current);
                if (hostChanged || hostDetached || darkNow != lastDark[0]) {
                    lastCanvas[0] = current;
                    lastDark[0] = darkNow;
                    try {
                        reconcile.run();
                    } catch (RuntimeException failure) {
                        dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                                "vertical-toolbar", "Vertical toolbar rebuild failed safely: " + failure.getMessage());
                    }
                }
            };
            final AWTEventListener structureListener = event -> {
                if (closed[0] || checkQueued[0]) {
                    return;
                }
                if (!isRelevantStructureEvent(event, lastMainRoot[0], lastCanvas[0])) {
                    return;
                }
                checkQueued[0] = true;
                EdtDispatch.postDeferred("verified-vertical-toolbar-host-operations", checkCanvas);
            };
            final Consumer<dev.turboism.sdk.cubism.ProjectFileOperationResult> closeListener = result -> {
                if (result.succeeded()
                        && result.request().operation() == dev.turboism.sdk.cubism.ProjectFileOperationType.CLOSE) {
                    EdtDispatch.postDeferred("verified-vertical-toolbar-host-operations", () -> {
                        if (!closed[0] && !installedHosts.isEmpty() && !hasOpenDocuments()) {
                            dismissAllRightDocks();
                        }
                    });
                }
            };
            if (projectFileLifecycle != null) {
                projectFileLifecycle.registerCompletionListener(closeListener);
            }
            final java.beans.PropertyChangeListener themeListener = event -> {
                if ("lookAndFeel".equals(event.getPropertyName())) {
                    EdtDispatch.postDeferred("verified-vertical-toolbar-host-operations", () -> {
                        if (!closed[0]) {
                            lastDark[0] = isDarkUi();
                            reconcile.run();
                        }
                    });
                }
            };
            try {
                Toolkit.getDefaultToolkit()
                        .addAWTEventListener(
                                structureListener, AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
            } catch (HeadlessException | SecurityException ignored) {
                // Headless test environments drive reconcile directly.
            }
            UIManager.addPropertyChangeListener(themeListener);
            return () -> onEdtEventually("vertical-toolbar", () -> {
                closed[0] = true;
                try {
                    Toolkit.getDefaultToolkit().removeAWTEventListener(structureListener);
                } catch (HeadlessException | SecurityException ignored) {
                    // Nothing to remove in headless mode.
                }
                if (projectFileLifecycle != null) {
                    projectFileLifecycle.unregisterCompletionListener(closeListener);
                }
                UIManager.removePropertyChangeListener(themeListener);
            });
        });
    }

    private void dismissAllRightDocks() {
        for (final JComponent host : installedHosts) {
            if (host.getClientProperty(SHARED_RIGHT_STRIP_KEY) instanceof RightDockPanel dock) {
                dock.dismissAndCollapse();
            }
        }
    }

    private boolean hasOpenDocuments() {
        try {
            final Object app;
            try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
                app = handles.appControllerInstance().invokeStatic();
            }
            if (app == null) {
                return false;
            }
            final Object pack = HostHandleBinder.invokeMethod(
                    dev.turboism.core.reflect.MethodHandleCache.method(app.getClass(), APP_COMPLETE_PACK_METHOD), app);
            if (pack == null) {
                return false;
            }
            final Object documents = HostHandleBinder.invokeMethod(
                    dev.turboism.core.reflect.MethodHandleCache.method(pack.getClass(), PACK_ALL_DOCS_METHOD), pack);
            return documents instanceof java.util.List<?> list && !list.isEmpty();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Preserve dock state when document-list reflection is unavailable in non-Cubism hosts.
            return true;
        }
    }

    private JComponent currentMainRootOrNull() {
        try {
            return jComponent(resolver, mainContainer());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static boolean isRelevantStructureEvent(
            final AWTEvent event, final JComponent knownMainRoot, final JComponent knownCanvas) {
        if (event instanceof WindowEvent windowEvent) {
            final int id = windowEvent.getID();
            if (id != WindowEvent.WINDOW_OPENED && id != WindowEvent.WINDOW_CLOSED) {
                return false;
            }
            final Window window = windowEvent.getWindow();
            if (!(window instanceof Frame)) {
                return false;
            }
            final Window mainWindow = knownMainRoot == null ? null : SwingUtilities.getWindowAncestor(knownMainRoot);
            return mainWindow == null || window == mainWindow;
        }
        if (!(event instanceof ContainerEvent containerEvent)) {
            return false;
        }
        final int id = containerEvent.getID();
        if (id != ContainerEvent.COMPONENT_ADDED && id != ContainerEvent.COMPONENT_REMOVED) {
            return false;
        }
        final Container container = containerEvent.getContainer();
        if (container == null) {
            return false;
        }
        final Component child = containerEvent.getChild();
        if (child != null && isTransientUiComponent(child)) {
            return false;
        }
        if (container instanceof JLayeredPane layeredPane
                && child != null
                && layeredPane.getLayer(child) >= JLayeredPane.POPUP_LAYER) {
            return false;
        }
        Window ancestorWindow = null;
        for (Component current = container; current != null; current = current.getParent()) {
            if (isTransientUiAncestor(current)) {
                return false;
            }
            if (current instanceof Window window) {
                ancestorWindow = window;
                break;
            }
        }
        if (ancestorWindow != null && !(ancestorWindow instanceof Frame)) {
            return false;
        }
        final Window mainWindow = knownMainRoot == null ? null : SwingUtilities.getWindowAncestor(knownMainRoot);
        if (mainWindow != null && ancestorWindow != null && ancestorWindow != mainWindow) {
            return false;
        }
        if (knownCanvas != null && knownCanvas.isShowing()) {
            if (container == knownCanvas || SwingUtilities.isDescendingFrom(knownCanvas, container)) {
                return true;
            }
            if (knownMainRoot != null
                    && (container == knownMainRoot || SwingUtilities.isDescendingFrom(knownMainRoot, container))) {
                return true;
            }
            return child != null
                    && (child == knownCanvas
                            || SwingUtilities.isDescendingFrom(knownCanvas, child)
                            || (id == ContainerEvent.COMPONENT_ADDED && containsGlCanvasSubtree(child)));
        }
        if (id == ContainerEvent.COMPONENT_ADDED && child != null && containsGlCanvasSubtree(child)) {
            return true;
        }
        if (knownMainRoot != null
                && (container == knownMainRoot
                        || SwingUtilities.isDescendingFrom(knownMainRoot, container)
                        || (knownCanvas != null
                                && (container == knownCanvas
                                        || SwingUtilities.isDescendingFrom(knownCanvas, container))))) {
            return true;
        }
        return false;
    }

    private static boolean isTransientUiComponent(final Component component) {
        return component instanceof JToolTip
                || component instanceof JPopupMenu
                || component instanceof CellRendererPane
                || component instanceof ComboPopup
                || component instanceof JMenuItem;
    }

    private static boolean isTransientUiAncestor(final Component component) {
        return isTransientUiComponent(component) || component instanceof JComboBox<?> || component instanceof JTable;
    }

    private static boolean containsGlCanvasSubtree(final Component component) {
        if (component == null) {
            return false;
        }
        if (component.getClass().getName().equals(GL_CANVAS_TYPE)) {
            return true;
        }
        if (component instanceof Container container) {
            for (final Component child : container.getComponents()) {
                if (containsGlCanvasSubtree(child)) {
                    return true;
                }
            }
        }
        return false;
    }

    private Registration install(final VerticalToolbarContributionDescriptor descriptor, final Consumer<String> click) {
        final Object mainContainer = mainContainer();
        final JComponent root = jComponent(resolver, mainContainer);
        final JComponent canvasContainer = canvasContainer(root);
        if (canvasContainer == null) {
            throw new IllegalStateException("Cubism modeling canvas container is unavailable");
        }
        final JComponent host = canvasContainer;
        final boolean left = descriptor.contribution().side() == VerticalToolbarContribution.VerticalSide.LEFT;
        final boolean right = !left;

        final String stripId = "turboism:" + descriptor.pluginId() + ":" + descriptor.contributionId();
        final JPanel strip = new JPanel();
        strip.setLayout(new BoxLayout(strip, right ? BoxLayout.Y_AXIS : BoxLayout.X_AXIS));
        strip.setName(stripId);
        strip.setOpaque(false);
        strip.setAlignmentX(Component.CENTER_ALIGNMENT);
        if (left) {
            strip.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
            strip.setMinimumSize(new java.awt.Dimension(STRIP_WIDTH, 28));
            strip.setPreferredSize(new java.awt.Dimension(STRIP_WIDTH, 200));
            strip.setMaximumSize(new java.awt.Dimension(STRIP_WIDTH, Integer.MAX_VALUE));
        }

        final RightDockPanel rightDock = right ? getOrCreateSharedRightDock(host) : null;
        final String groupId = resolveGroupId(descriptor.contributionId());
        strip.putClientProperty(RightDockPanel.STRIP_GROUP_PROPERTY, groupId);
        final List<RightDockPanel.TabEntry> registeredTabs = new ArrayList<>();
        final List<Map.Entry<JComponent, String>> relocatedAnchors = new ArrayList<>();
        for (final VerticalToolbarContribution.ToolButton button :
                descriptor.contribution().buttons()) {
            final String nativeId = stripId + "." + button.id();
            final Runnable trigger = () -> click.accept(button.actionId());
            final Consumer<String> wrappedClick = actionId -> {
                if (rightDock != null) {
                    rightDock.recordActiveTabId(nativeId);
                }
                click.accept(actionId);
            };
            final Object nativeButton = createNativeIconButton(
                    resolver,
                    icon(descriptor.pluginId(), button.iconResourcePath()),
                    nativeId,
                    button.tooltipKey(),
                    BUTTON_SIZE,
                    () -> wrappedClick.accept(button.actionId()));
            final JComponent anchor = jComponent(resolver, nativeButton);
            anchor.setAlignmentX(Component.CENTER_ALIGNMENT);
            anchor.putClientProperty(FLYOUT_ANCHOR, new FlyoutAnchor(anchor, right));
            strip.add(anchor);
            if (right) {
                final java.awt.Dimension gap = new java.awt.Dimension(0, RightDockPanel.DEFAULT_BUTTON_GAP);
                final Box.Filler spacer = new Box.Filler(gap, gap, gap);
                anchor.putClientProperty(RightDockPanel.ANCHOR_SPACER_PROPERTY, spacer);
                strip.add(spacer);
            } else {
                strip.add(Box.createHorizontalStrut(RightDockPanel.DEFAULT_BUTTON_GAP));
            }
            if (rightDock != null) {
                final String effectiveGroupId = rightDock.resolvePersistedGroupId(nativeId, groupId);
                if (!effectiveGroupId.equals(groupId)) {
                    relocatedAnchors.add(Map.entry(anchor, effectiveGroupId));
                }
                final RightDockPanel.TabEntry entry =
                        new RightDockPanel.TabEntry(nativeId, button.tooltipKey(), anchor, trigger, effectiveGroupId);
                rightDock.registerTab(entry);
                registeredTabs.add(entry);
            }
        }

        if (right) {
            rightDock.stripSlots().add(strip);
            for (final Map.Entry<JComponent, String> relocated : relocatedAnchors) {
                rightDock.relocateAnchorStrip(relocated.getKey(), relocated.getValue());
            }
            rightDock.refreshStripGroupDividers();
            installedHosts.add(host);
            rightDock.revalidate();
            rightDock.repaint();
            host.revalidate();
            host.repaint();
            dev.turboism.runtime.log.RuntimeDiagnostics.info(
                    "vertical-toolbar",
                    "Attached vertical toolbar " + stripId + " buttons="
                            + descriptor.contribution().buttons().size() + " host="
                            + host.getClass().getSimpleName() + " layout="
                            + (host.getLayout() == null
                                    ? "null"
                                    : host.getLayout().getClass().getSimpleName())
                            + " showing=" + host.isShowing());

            return () -> onEdtEventually("vertical-toolbar", () -> {
                rightDock.unregisterTabs(registeredTabs);
                rightDock.stripSlots().remove(strip);
                rightDock.refreshStripGroupDividers();
                if (rightDock.stripSlots().getComponentCount() == 0) {
                    rightDock.collapse();
                    installedHosts.remove(host);
                    host.remove(rightDock);
                    if (host.getClientProperty(SHARED_RIGHT_STRIP_KEY) == rightDock) {
                        host.putClientProperty(SHARED_RIGHT_STRIP_KEY, null);
                    }
                } else {
                    rightDock.revalidate();
                    rightDock.repaint();
                }
                host.revalidate();
                host.repaint();
            });
        }

        // LEFT: insert before the draw-depth control.
        host.add(strip, 0);
        host.revalidate();
        host.repaint();

        return () -> onEdtEventually("vertical-toolbar", () -> {
            host.remove(strip);
            host.revalidate();
            host.repaint();
        });
    }

    private static String resolveGroupId(final String contributionId) {
        if (contributionId != null
                && contributionId.startsWith(GROUP_CONTRIBUTION_PREFIX)
                && !DEFAULT_GROUP_CONTRIBUTION.equals(contributionId)) {
            return contributionId;
        }
        return RightDockPanel.DEFAULT_GROUP_ID;
    }

    /**
     * Resolves the live button for a toolbar-owned floating panel.
     *
     * @param pluginId the plugin id
     * @param toolbar the toolbar
     * @param button the button
     * @return the flyout anchor
     */
    public static Optional<FlyoutAnchor> flyoutAnchor(
            final String pluginId, final String toolbar, final String button) {
        final String name = "turboism:" + pluginId + ":" + toolbar + "." + button;
        for (final Window window : Window.getWindows()) {
            final Optional<FlyoutAnchor> anchor = findFlyoutAnchor(window, name);
            if (anchor.isPresent()) {
                return anchor;
            }
        }
        return Optional.empty();
    }

    private static Optional<FlyoutAnchor> findFlyoutAnchor(final Component component, final String name) {
        return findFlyoutAnchor(component, name, false);
    }

    private static Optional<FlyoutAnchor> findFlyoutAnchor(
            final Component component, final String name, final boolean insideShowingDock) {
        final boolean dockShowing = component instanceof RightDockPanel && component.isShowing();
        if (!component.isShowing() && !insideShowingDock) {
            return Optional.empty();
        }
        if (component instanceof JComponent swing
                && name.equals(swing.getName())
                && swing.getClientProperty(FLYOUT_ANCHOR) instanceof FlyoutAnchor anchor) {
            return Optional.of(anchor);
        }
        if (component instanceof Container container) {
            final boolean childInDock = insideShowingDock || dockShowing;
            for (final Component child : container.getComponents()) {
                final Optional<FlyoutAnchor> anchor = findFlyoutAnchor(child, name, childInDock);
                if (anchor.isPresent()) {
                    return anchor;
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Carries the anchor position and preferred side of its flyout.
     *
     * @param component the component
     * @param opensLeft whether opens left is enabled
     */
    public record FlyoutAnchor(JComponent component, boolean opensLeft) {}

    static JComponent canvasContainer(final JComponent root) {
        final JComponent showing = findCanvasContainer(root, true);
        return showing != null ? showing : findCanvasContainer(root, false);
    }

    static JComponent canvasParent(final JComponent root) {
        final JComponent canvas = canvasContainer(root);
        if (canvas == null) {
            return null;
        }
        return canvas.getParent() instanceof JComponent parent ? parent : null;
    }

    /** Cubism adds nested containers for dock layouts. The Swing tree bounds the search. */
    private static JComponent findCanvasContainer(final JComponent component, final boolean requireShowing) {
        for (final Component child : component.getComponents()) {
            if (!(child instanceof JComponent swing)) {
                continue;
            }
            if (requireShowing && !swing.isShowing()) {
                continue;
            }
            // The container whose DIRECT child is the GL canvas holds the
            // horizontal [draw-depth | canvas] layout.
            if (containsGlCanvas(swing)) {
                return swing;
            }
            final JComponent found = findCanvasContainer(swing, requireShowing);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static boolean containsGlCanvas(final JComponent component) {
        for (final Component child : component.getComponents()) {
            if (child.getClass().getName().equals(GL_CANVAS_TYPE)) {
                return true;
            }
        }
        return false;
    }

    static JComponent jComponent(final VerifiedMemberResolver resolver, final Object widget) {
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
            return jComponent(handles, widget);
        }
    }

    static JComponent jComponent(final GeneratedUiToolbarCallSites handles, final Object widget) {
        final Object value = handles.widgetJComponent().invoke(widget);
        if (!(value instanceof JComponent component)) {
            throw new IllegalStateException("Cubism widget JComponent is unavailable");
        }
        return component;
    }

    private Object mainContainer() {
        final Object container;
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
            final Object app = handles.appControllerInstance().invokeStatic();
            final Object mainFrame = handles.appControllerMainFrame().invoke(app);
            if (mainFrame == null) {
                throw new IllegalStateException("Cubism main frame is not ready");
            }
            final Object view = handles.mainFrameView().invoke(mainFrame);
            if (view == null) {
                throw new IllegalStateException("Cubism main frame view is not ready");
            }
            container = handles.mainFrameViewMainContainer().read(view);
        }
        if (container == null) {
            throw new IllegalStateException("Cubism main container is not ready");
        }
        return container;
    }

    /** Builds a native Cubism CIconButton (host hover/pressed visuals) and wires the click. */
    static Object createNativeIconButton(
            final VerifiedMemberResolver resolver,
            final Icon icon,
            final String nativeId,
            final String tooltip,
            final int buttonSize,
            final Runnable onClick) {
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
            return createNativeIconButton(resolver, handles, icon, nativeId, tooltip, buttonSize, onClick);
        }
    }

    /** Builds a native Cubism CIconButton within an existing verified call-site scope. */
    static Object createNativeIconButton(
            final VerifiedMemberResolver resolver,
            final GeneratedUiToolbarCallSites handles,
            final Icon icon,
            final String nativeId,
            final String tooltip,
            final int buttonSize,
            final Runnable onClick) {
        final Object callback = resolver.createFunctionalConstructorArgumentProxy(ICON_BUTTON_CREATE, 1, ignored -> {
            onClick.run();
            return kotlinUnit(resolver);
        });
        final Object nativeButton = handles.iconButtonCreate().construct(icon, callback);
        handles.widgetSetName().invoke(nativeButton, nativeId);
        handles.widgetSetTooltip().invoke(nativeButton, tooltip);
        handles.widgetSetPrefWidth().invoke(nativeButton, buttonSize);
        handles.widgetSetPrefHeight().invoke(nativeButton, buttonSize);
        return nativeButton;
    }

    static Object kotlinUnit(final VerifiedMemberResolver resolver) {
        return HostKotlinInterop.kotlinUnit(resolver.hostClassLoader(), "toolbar callback");
    }

    private static RightDockPanel getOrCreateSharedRightDock(final JComponent host) {
        if (host.getClientProperty(SHARED_RIGHT_STRIP_KEY) instanceof RightDockPanel existing
                && existing.getParent() == host) {
            return existing;
        }
        final RightDockPanel dock = new RightDockPanel();
        host.putClientProperty(SHARED_RIGHT_STRIP_KEY, dock);
        host.add(dock, host.getComponentCount());
        return dock;
    }

    private Icon icon(final String pluginId, final String resourcePath) {
        if (BUILTIN_TURBOISM_ICON.equals(resourcePath)) {
            return turboismIcon();
        }
        if (resourcePath.startsWith(NATIVE_ICON_PREFIX)) {
            final String key = resourcePath.substring(NATIVE_ICON_PREFIX.length());
            return loadNativeIcon(key)
                    .or(() -> loadSelfResourceScaledIcon(TURBOISM_WINDOW_ICON_RESOURCE))
                    .orElseGet(VerifiedVerticalToolbarHostOperations::fallbackMonogramIcon);
        }
        final URL url = resources.resource(pluginId, resourcePath).orElse(null);
        if (url == null) {
            throw new IllegalStateException("vertical-toolbar icon is unavailable: " + pluginId + ":" + resourcePath);
        }
        return loadUrlIcon(url);
    }

    /** Shares the product icon that the shell selects for the current session. */
    static Icon turboismIcon() {
        final Image image = TurboismWindowFactory.windowIcon();
        if (image instanceof BufferedImage buffered) return scaleIconIfNeeded(buffered);
        if (image != null) return new ScaledIcon(new ImageIcon(image), ICON_SIZE, ICON_SIZE);
        return fallbackMonogramIcon();
    }

    private static Optional<Icon> loadSelfResourceScaledIcon(final String path) {
        try (InputStream stream = VerifiedVerticalToolbarHostOperations.class.getResourceAsStream("/" + path)) {
            if (stream == null) {
                return Optional.empty();
            }
            final BufferedImage image = ImageIO.read(stream);
            return image == null ? Optional.empty() : Optional.of(scaleIconIfNeeded(image));
        } catch (IOException ignored) {
            return Optional.empty();
        }
    }

    private static Icon fallbackMonogramIcon() {
        final BufferedImage image = new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = image.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(120, 128, 138));
            g2.fillRoundRect(2, 2, ICON_SIZE - 4, ICON_SIZE - 4, 4, 4);
        } finally {
            g2.dispose();
        }
        return new ImageIcon(image);
    }

    private Optional<Icon> loadNativeIcon(final String key) {
        try {
            final CubismIcon cubismIcon = CubismIcon.valueOf(key);
            final int targetSize = cubismIcon == CubismIcon.PROJECT ? PROJECT_ICON_SIZE : ICON_SIZE;
            return nativeIconResolver
                    .apply(new UiIconRef(cubismIcon), false)
                    .map(icon -> icon.getIconWidth() == targetSize && icon.getIconHeight() == targetSize
                            ? icon
                            : new ScaledIcon(icon, ICON_SIZE, targetSize));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    /** Scales a logical-16 native CubismIcon cleanly to vertical-toolbar button size. */
    private static final class ScaledIcon implements Icon {
        private final Icon delegate;
        private final int boxSize;
        private final int drawSize;

        private ScaledIcon(final Icon delegate, final int boxSize, final int drawSize) {
            this.delegate = delegate;
            this.boxSize = boxSize;
            this.drawSize = drawSize;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            final int sourceWidth = Math.max(1, delegate.getIconWidth());
            final int sourceHeight = Math.max(1, delegate.getIconHeight());
            final int offset = (boxSize - drawSize) / 2;
            final Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.translate(x + offset, y + offset);
                g2.scale((double) drawSize / sourceWidth, (double) drawSize / sourceHeight);
                delegate.paintIcon(c, g2, 0, 0);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return boxSize;
        }

        @Override
        public int getIconHeight() {
            return boxSize;
        }
    }

    private static boolean isDarkUi() {
        return TurboismThemeTokens.isDark();
    }

    private static Icon loadUrlIcon(final URL url) {
        try (InputStream stream = url.openStream()) {
            final BufferedImage image = ImageIO.read(stream);
            if (image != null) {
                return image.getWidth() > BUTTON_SIZE || image.getHeight() > BUTTON_SIZE
                        ? new HiDpiIcon(List.of(image), ICON_SIZE)
                        : new ImageIcon(image);
            }
        } catch (IOException ignored) {
            // Fall through to standard ImageIcon.
        }
        return new ImageIcon(url);
    }

    private static Icon scaleIconIfNeeded(final BufferedImage source) {
        return new HiDpiIcon(List.of(source), ICON_SIZE);
    }

    /** Paints the sharpest available physical-resolution image variant for the active Graphics2D scale. */
    private static final class HiDpiIcon implements Icon {
        private final List<BufferedImage> variants;
        private final int logicalSize;
        private final int inset;

        private HiDpiIcon(final List<BufferedImage> variants, final int logicalSize) {
            this(variants, logicalSize, 0);
        }

        private HiDpiIcon(final List<BufferedImage> variants, final int logicalSize, final int inset) {
            this.variants = variants.stream()
                    .sorted(Comparator.comparingInt(BufferedImage::getWidth))
                    .toList();
            this.logicalSize = logicalSize;
            this.inset = inset;
        }

        @Override
        public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
            final Graphics2D g2 = (Graphics2D) g.create();
            try {
                final int drawSize = Math.max(1, logicalSize - inset * 2);
                final double scale = Math.max(1.0, Math.abs(g2.getTransform().getScaleX()));
                final int targetPhysical = (int) Math.ceil(drawSize * scale);
                BufferedImage chosen = variants.get(variants.size() - 1);
                for (final BufferedImage candidate : variants) {
                    if (candidate.getWidth() >= targetPhysical) {
                        chosen = candidate;
                        break;
                    }
                }
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.drawImage(chosen, x + inset, y + inset, drawSize, drawSize, null);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return logicalSize;
        }

        @Override
        public int getIconHeight() {
            return logicalSize;
        }
    }

    static <T> T onEdt(final String scope, final Supplier<T> operation) {
        return EdtDispatch.call(scope + " EDT operation", operation::get);
    }

    /**
     * Idempotent removal work: on acceptance timeout the task stays queued and still runs
     * exactly once when the EDT drains, so a closed contribution is never orphaned.
     */
    static void onEdtEventually(final String scope, final Runnable operation) {
        EdtDispatch.runEventually(scope + " EDT removal", operation);
    }
}

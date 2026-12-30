package dev.turboism.ui.panel;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.i18n.CubismHostLocale;
import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.EmbeddedPanelId;
import dev.turboism.sdk.ui.PaletteFlyoutRequest;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.PanelTabSelection;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.ui.action.EditorUiActionRouter;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.SharedViewStateAdapter;
import dev.turboism.ui.panel.host.NativeFloatingPanelBridge;
import dev.turboism.ui.panel.host.NativeHostHandles.FloatingEntry;
import dev.turboism.ui.panel.host.NativeHostHandles.FloatingPanel;
import dev.turboism.ui.panel.host.NativeHostHandles.NativeDock;
import dev.turboism.ui.panel.host.NativeHostHandles.NativePanel;
import dev.turboism.ui.panel.host.NativeHostHandles.WindowMenuItem;
import dev.turboism.ui.panel.host.NativeWindowMenuBridge;
import dev.turboism.ui.panel.host.NativeWorkspaceDockOperations;
import dev.turboism.ui.toolbar.RightDockPanel;
import dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor;
import java.awt.BorderLayout;
import java.awt.Component;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Exact-version Cubism embedded-panel operations restricted to verified aliases. */
public final class VerifiedEmbeddedPanelHostOperations implements EmbeddedPanelHostOperations {

    private static final String CUSTOM_PALETTE_PREFIX = "turboism:";
    private static final String PALETTE_GET_NAME_METHOD = "getName";
    private static final String PALETTE_GET_PANEL_METHOD = hostSymbol("cpmPalette.getPanel");

    private final VerifiedMemberResolver resolver;
    private final DockTreeTraversal traversal;
    private final NativeWorkspaceDockOperations dockOps;
    private final NativeWindowMenuBridge windowMenuBridge;
    private final NativeFloatingPanelBridge floatingBridge;
    private final EditorUiActionRouter actionRouter;
    private final Map<Object, NativePanel> panels = new IdentityHashMap<>();
    private final Map<Object, JPanel> stableContentRoots = Collections.synchronizedMap(new IdentityHashMap<>());
    private final Map<JComponent, SharedComponentPortal> sharedPortals = new IdentityHashMap<>();
    private final Set<String> observedNativePaletteIds = new LinkedHashSet<>();
    private final FloatingFrameLifecycle floatingFrameLifecycle = new FloatingFrameLifecycle();
    private final PaletteDragGuard paletteDragGuard = new PaletteDragGuard();
    private final VerticalToolbarFlyout.SharedHost sharedFlyoutHost = new VerticalToolbarFlyout.SharedHost();
    private volatile long hostGeneration = Long.MIN_VALUE;
    private final Supplier<Locale> locale;
    private final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver;
    private volatile SharedViewStateAdapterFactory viewStateAdapterFactory;
    private volatile boolean hostActive;

    /** Creates a new {@code VerifiedEmbeddedPanelHostOperations} instance. */
    public VerifiedEmbeddedPanelHostOperations(
            final VerifiedMemberResolver resolver, final EditorUiActionRouter actionRouter) {
        this(resolver, actionRouter, CubismHostLocale::resolve);
    }

    /** Creates a new {@code VerifiedEmbeddedPanelHostOperations} instance. */
    public VerifiedEmbeddedPanelHostOperations(
            final VerifiedMemberResolver resolver, final EditorUiActionRouter actionRouter, final Locale locale) {
        this(resolver, actionRouter, fixedLocale(locale));
    }

    /**
     * @param locale resolves the effective locale at render time, so a locale
     *     settled after this operations object's construction is honored
     * @param resolver the resolver
     * @param actionRouter the action router
     */
    public VerifiedEmbeddedPanelHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiActionRouter actionRouter,
            final Supplier<Locale> locale) {
        this(resolver, actionRouter, locale, (reference, disabled) -> Optional.empty());
    }

    /** Creates a new {@code VerifiedEmbeddedPanelHostOperations} instance. */
    public VerifiedEmbeddedPanelHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiActionRouter actionRouter,
            final Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        this(resolver, actionRouter, fixedLocale(locale), iconResolver);
    }

    /** Creates operations with a render-time locale supplier and an icon resolver. */
    public VerifiedEmbeddedPanelHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiActionRouter actionRouter,
            final Supplier<Locale> locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.traversal = new DockTreeTraversal(resolver);
        this.dockOps = new NativeWorkspaceDockOperations(
                resolver, this.traversal, VerifiedEmbeddedPanelHostOperations::readPaletteTitle);
        this.windowMenuBridge = new NativeWindowMenuBridge(
                resolver,
                VerifiedEmbeddedPanelHostOperations::putPaletteMenuEntry,
                VerifiedEmbeddedPanelHostOperations::removePaletteMenuEntry);
        this.floatingBridge =
                new NativeFloatingPanelBridge(resolver, this.dockOps, frameLifecycleHooks(this.floatingFrameLifecycle));
        this.actionRouter = Objects.requireNonNull(actionRouter, "actionRouter");
        this.locale = Objects.requireNonNull(locale, "locale");
        this.iconResolver = Objects.requireNonNull(iconResolver, "iconResolver");
    }

    private static NativeFloatingPanelBridge.FrameLifecycleHooks frameLifecycleHooks(
            final FloatingFrameLifecycle lifecycle) {
        return new NativeFloatingPanelBridge.FrameLifecycleHooks() {
            @Override
            public void remember(final Object f, final Object p, final Object s, final Object b) {
                lifecycle.remember(f, p, s, b);
            }

            @Override
            public List<FloatingEntry> beginClose(final Object f) {
                return lifecycle.beginClose(f).stream()
                        .map(e -> new FloatingEntry(e.palette(), e.siblingAnchor(), e.originalBox()))
                        .toList();
            }

            @Override
            public void forget(final Object p) {
                lifecycle.forget(p);
            }
        };
    }

    private static Supplier<Locale> fixedLocale(final Locale locale) {
        final Locale required = Objects.requireNonNull(locale, "locale");
        return () -> required;
    }

    /**
     * Binds the session adapter factory so shared views isolate filter and selection state.
     *
     * @param factory per-view state adapter factory, or {@code null} to clear
     */
    public void bindViewStateAdapterFactory(final SharedViewStateAdapterFactory factory) {
        this.viewStateAdapterFactory = factory;
    }

    @Override
    public void bindHostGeneration(final long generation) {
        if (generation <= 0) {
            throw new IllegalArgumentException("generation must be positive");
        }
        synchronized (stableContentRoots) {
            hostGeneration = generation;
            hostActive = true;
        }
    }

    @Override
    public void invalidateHost() {
        synchronized (stableContentRoots) {
            hostActive = false;
            stableContentRoots.clear();
            floatingBridge.clearFloatTimestamps();
        }
        SwingUtilities.invokeLater(() -> {
            observedNativePaletteIds.clear();
            sharedFlyoutHost.dispose();
            for (final SharedComponentPortal portal : List.copyOf(sharedPortals.values())) {
                portal.restoreAndClose();
            }
            sharedPortals.clear();
            paletteDragGuard.detach();
        });
    }

    /** Refreshes presentation-only state in all retained embedded/floating content roots. */
    public void refreshPresentation() {
        onEdt(() -> {
            final List<JPanel> roots;
            synchronized (stableContentRoots) {
                if (!hostActive) {
                    return null;
                }
                roots = List.copyOf(stableContentRoots.values());
            }
            for (JPanel root : roots) {
                try {
                    SwingPanelViewRenderer.refreshInlineLabelPresentation(root);
                    root.revalidate();
                    root.repaint();
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    RuntimeDiagnostics.error(
                            "embedded-panels", "Embedded-panel presentation refresh failed safely", failure);
                }
            }
            return null;
        });
    }

    int retainedStableContentRootCountForTest() {
        return onEdt(() -> stableContentRoots.size());
    }

    @Override
    public PanelHandle addPanel(
            final EmbeddedPanelContributionDescriptor descriptor,
            final BiConsumer<String, Optional<UiActionEvent>> action) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(action, "action");
        return onEdt(() -> VerticalToolbarFlyout.target(descriptor.placement())
                .map(target -> installFlyout(descriptor, target))
                .orElseGet(() -> install(descriptor, action)));
    }

    @Override
    public Registration onRebuild(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        return () -> {};
    }

    /** Removes empty dock palette boxes from the current workspace split tree. */
    public void cleanEmptyDocks() {
        cleanEmptyDocks(hostGeneration);
    }

    void cleanEmptyDocks(final long expectedGeneration) {
        onEdtEventually(() -> {
            requireActiveHost(expectedGeneration);
            final NativeDock dock = dockOps.resolveDock();
            pruneEmptyBoxes(dockOps.requireWorkspaceRootComponent(dock));
            resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_VERIFY_CLEANUP, dock.paletteManager());
            dockOps.refresh(dock);
        });
    }

    /** Recursively removes empty palette boxes and split branches. */
    void pruneEmptyBoxes(final Object component) {
        traversal.pruneEmptyBoxes(component);
    }

    /** Lists all native and custom palette tabs docked in the current workspace. */
    public List<PaletteTabInfo> listPaletteTabs() {
        return onEdt(() -> {
            final long generation = hostGeneration;
            if (generation != Long.MIN_VALUE && !hostActive) {
                return List.of();
            }
            return dockOps.listPaletteTabs(dockOps.resolveDock(), observedNativePaletteIds, panels.values());
        });
    }

    /** Borrows a live workspace palette component into the shared vertical-toolbar flyout. */
    public Registration openPaletteFlyout(final String pluginId, final PaletteFlyoutRequest request) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(request, "request");
        return onEdt(() -> {
            final long generation = hostGeneration;
            if (generation != Long.MIN_VALUE) {
                requireActiveHost(generation);
            }
            final var anchor =
                    new VerticalToolbarFlyout.Target(request.toolbarId(), request.buttonId()).requireAnchor(pluginId);
            final NativeDock dock = dockOps.resolveDock();
            final Object palette = dockOps.resolvePaletteById(dock, request.paletteId());
            if (palette == null) {
                throw new IllegalStateException("Cubism palette is unavailable: " + request.paletteId());
            }
            final String title = readPaletteTitle(palette, request.paletteId());
            final PaletteTabInfo.Kind kind = paletteKind(request.paletteId());
            final JComponent liveContent = resolvePaletteContent(palette);
            final SharedViewStateAdapterFactory adapterFactory = viewStateAdapterFactory;
            final Supplier<SharedViewStateAdapter> viewStateAdapterSupplier = () ->
                    adapterFactory == null ? null : adapterFactory.create(kind, liveContent, !request.syncFilter());
            return mountNativePaletteOrBorrow(
                    anchor,
                    title,
                    kind,
                    liveContent,
                    () -> {
                        final var source = dockOps.buildBorrowSource(dock, palette, request.paletteId());
                        return new BorrowFallback(source.cardKey(), source.reselectSource());
                    },
                    request.syncScrollPosition(),
                    request.syncSelection(),
                    request.syncExpandState(),
                    viewStateAdapterSupplier);
        });
    }

    Registration mountNativePaletteOrBorrow(
            final FlyoutAnchor anchor,
            final String title,
            final PaletteTabInfo.Kind kind,
            final JComponent liveContent,
            final Supplier<BorrowFallback> fallbackSupplier) {
        return mountNativePaletteOrBorrow(
                anchor, title, kind, liveContent, fallbackSupplier, false, true, true, () -> null);
    }

    Registration mountNativePaletteOrBorrow(
            final FlyoutAnchor anchor,
            final String title,
            final PaletteTabInfo.Kind kind,
            final JComponent liveContent,
            final Supplier<BorrowFallback> fallbackSupplier,
            final boolean syncScrollPosition) {
        return mountNativePaletteOrBorrow(
                anchor, title, kind, liveContent, fallbackSupplier, syncScrollPosition, true, true, () -> null);
    }

    Registration mountNativePaletteOrBorrow(
            final FlyoutAnchor anchor,
            final String title,
            final PaletteTabInfo.Kind kind,
            final JComponent liveContent,
            final Supplier<BorrowFallback> fallbackSupplier,
            final boolean syncScrollPosition,
            final SharedViewStateAdapter viewStateAdapter) {
        return mountNativePaletteOrBorrow(
                anchor,
                title,
                kind,
                liveContent,
                fallbackSupplier,
                syncScrollPosition,
                true,
                true,
                () -> viewStateAdapter);
    }

    Registration mountNativePaletteOrBorrow(
            final FlyoutAnchor anchor,
            final String title,
            final PaletteTabInfo.Kind kind,
            final JComponent liveContent,
            final Supplier<BorrowFallback> fallbackSupplier,
            final boolean syncScrollPosition,
            final boolean syncSelection,
            final boolean syncExpandState,
            final Supplier<SharedViewStateAdapter> viewStateAdapterSupplier) {
        final BorrowFallback fallback = fallbackSupplier.get();
        return mountBorrowedPalette(
                anchor,
                title,
                liveContent,
                fallback.cardKey(),
                fallback.reselectSource(),
                syncScrollPosition,
                syncSelection,
                syncExpandState,
                viewStateAdapterSupplier);
    }

    record BorrowFallback(String cardKey, Runnable reselectSource) {}

    static PaletteTabInfo.Kind paletteKind(final String paletteId) {
        return CubismPaletteHostProfile.classifyPaletteKind(paletteId, paletteId.startsWith(CUSTOM_PALETTE_PREFIX));
    }

    /** Reports whether a palette identifier names the native Cubism parameter palette. */
    static boolean isNativeParameterPalette(final String paletteId) {
        return paletteKind(paletteId) == PaletteTabInfo.Kind.PARAMETER;
    }

    /** Test seam exercising live palette borrow/restore inside the shared flyout host. */
    Registration mountBorrowedPalette(final FlyoutAnchor anchor, final String title, final JComponent liveContent) {
        return mountBorrowedPalette(anchor, title, liveContent, null, null);
    }

    Registration mountBorrowedPalette(
            final FlyoutAnchor anchor,
            final String title,
            final JComponent liveContent,
            final String cardKey,
            final Runnable reselectSource) {
        return mountBorrowedPalette(anchor, title, liveContent, cardKey, reselectSource, false, null);
    }

    Registration mountBorrowedPalette(
            final FlyoutAnchor anchor,
            final String title,
            final JComponent liveContent,
            final String cardKey,
            final Runnable reselectSource,
            final boolean syncScrollPosition) {
        return mountBorrowedPalette(
                anchor, title, liveContent, cardKey, reselectSource, syncScrollPosition, true, true, () -> null);
    }

    Registration mountBorrowedPalette(
            final FlyoutAnchor anchor,
            final String title,
            final JComponent liveContent,
            final String cardKey,
            final Runnable reselectSource,
            final boolean syncScrollPosition,
            final SharedViewStateAdapter viewStateAdapter) {
        return mountBorrowedPalette(
                anchor,
                title,
                liveContent,
                cardKey,
                reselectSource,
                syncScrollPosition,
                true,
                true,
                () -> viewStateAdapter);
    }

    Registration mountBorrowedPalette(
            final FlyoutAnchor anchor,
            final String title,
            final JComponent liveContent,
            final String cardKey,
            final Runnable reselectSource,
            final boolean syncScrollPosition,
            final boolean syncSelection,
            final boolean syncExpandState,
            final Supplier<SharedViewStateAdapter> viewStateAdapterSupplier) {
        final SharedComponentPortal existing = sharedPortals.get(liveContent);
        final SharedComponentPortal portal;
        if (existing != null && !existing.isClosed()) {
            portal = existing;
            portal.setScrollSyncPosition(syncScrollPosition);
            portal.setSyncSelection(syncSelection);
            portal.setSyncExpandState(syncExpandState);
        } else {
            final SharedViewStateAdapter adapter =
                    viewStateAdapterSupplier == null ? null : viewStateAdapterSupplier.get();
            portal = SharedComponentPortal.attach(
                    liveContent,
                    cardKey,
                    reselectSource,
                    () -> sharedPortals.remove(liveContent),
                    syncScrollPosition,
                    syncSelection,
                    syncExpandState,
                    adapter);
            sharedPortals.put(liveContent, portal);
        }

        final AtomicReference<VerticalToolbarFlyout> flyoutRef = new AtomicReference<>();
        final SharedComponentPortal.SharedComponentView flyoutView =
                portal.openSecondaryView(syncScrollPosition, syncSelection, syncExpandState, () -> {
                    final VerticalToolbarFlyout active = flyoutRef.get();
                    if (active != null) {
                        active.close();
                    }
                });
        final NativeWorkspaceDockOperations.FlyoutShell frame = NativeWorkspaceDockOperations.createFlyoutShell(
                title,
                flyoutView,
                RightDockPanel.COLLAPSE_GLYPH,
                VerticalToolbarFlyout.FLYOUT_HEADER_PROPERTY,
                () -> RightDockPanel.findFor(anchor.component())
                        .map(dock -> dock.triggerTabForAnchor(anchor.component()))
                        .orElse(false),
                () -> {
                    final VerticalToolbarFlyout active = flyoutRef.get();
                    if (active != null) {
                        active.close();
                    }
                });

        final AtomicBoolean released = new AtomicBoolean();
        final Runnable release = () -> {
            if (released.compareAndSet(false, true)) {
                portal.closeSecondaryView(flyoutView);
            }
        };
        final VerticalToolbarFlyout flyout = new VerticalToolbarFlyout(
                sharedFlyoutHost, anchor, title, frame.root(), VerticalToolbarFlyout.PALETTE_SIZE, release);
        flyoutRef.set(flyout);
        return () -> onEdtEventually(() -> {
            flyout.close();
            release.run();
        });
    }

    private JComponent resolvePaletteContent(final Object palette) {
        try {
            final Method getPanel = HostHandleBinder.publicMethod(palette.getClass(), PALETTE_GET_PANEL_METHOD);
            final Object widget = HostHandleBinder.invokeMethod(getPanel, palette);
            if (widget == null) {
                throw new IllegalStateException("Cubism palette has no content widget");
            }
            if (widget instanceof JComponent swing) {
                return swing;
            }
            final Object component = resolver.invoke(UiEmbeddedPanelAliases.WIDGET_JCOMPONENT, widget);
            if (!(component instanceof JComponent swing)) {
                throw new IllegalStateException("Cubism palette widget JComponent is unavailable");
            }
            return swing;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cubism palette content accessor is unavailable", failure);
        }
    }

    private static String readPaletteTitle(final Object palette, final String fallbackId) {
        try {
            final Method getName = HostHandleBinder.publicMethod(palette.getClass(), PALETTE_GET_NAME_METHOD);
            final Object raw = HostHandleBinder.invokeMethod(getName, palette);
            if (raw instanceof String name && !name.isBlank()) {
                return name.trim();
            }
        } catch (ReflectiveOperationException ignored) {
            // Fall back to palette ID when host name accessor is absent.
        }
        return fallbackId;
    }

    /** Registers one palette check item in the host paletteMenuMap (JDK HashMap). */
    private static void putPaletteMenuEntry(final Object paletteMenuMap, final Object paletteId, final Object item) {
        try {
            final Method put = HostHandleBinder.publicMethod(HashMap.class, "put", Object.class, Object.class);
            HostHandleBinder.invokeMethod(put, paletteMenuMap, paletteId, item);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cubism palette Window-menu map is not writable", failure);
        }
    }

    /** Removes the palette check item from the host paletteMenuMap (JDK HashMap). */
    private static void removePaletteMenuEntry(final Object paletteMenuMap, final Object paletteId) {
        try {
            final Method remove = HostHandleBinder.publicMethod(HashMap.class, "remove", Object.class);
            HostHandleBinder.invokeMethod(remove, paletteMenuMap, paletteId);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cubism palette Window-menu map is not writable during cleanup", failure);
        }
    }

    private PanelHandle installFlyout(
            final EmbeddedPanelContributionDescriptor descriptor, final VerticalToolbarFlyout.Target target) {
        final long generation = hostGeneration;
        if (generation != Long.MIN_VALUE) {
            requireActiveHost(generation);
        }
        final var anchor = target.requireAnchor(descriptor.pluginId());
        final Optional<HistoryPanelViewport> historyViewport = HistoryPanelViewport.forPanel(descriptor);
        final JComponent rendered = buildContentRoot(descriptor);
        final JPanel root = new JPanel(new BorderLayout());
        root.add(rendered, BorderLayout.CENTER);
        final VerticalToolbarFlyout flyout = new VerticalToolbarFlyout(
                sharedFlyoutHost, anchor, descriptor.title(), root, VerticalToolbarFlyout.DEFAULT_SIZE, null);
        final EmbeddedPanelId panelId = new EmbeddedPanelId(descriptor.contributionId());
        final AtomicBoolean closed = new AtomicBoolean();
        final AtomicReference<EmbeddedPanelContributionDescriptor> current = new AtomicReference<>(descriptor);
        final var sections = PanelCollapsibleContentCoordinator.shared();
        final Registration sectionChanges = sections.onContentChanged(
                panelId,
                () -> SwingUtilities.invokeLater(() -> {
                    if (!closed.get() && generation == hostGeneration && (generation == Long.MIN_VALUE || hostActive)) {
                        updateFlyoutContent(root, current.get(), historyViewport);
                    }
                }));
        try {
            synchronized (stableContentRoots) {
                if (generation != Long.MIN_VALUE) {
                    requireActiveHost(generation);
                }
                stableContentRoots.put(flyout, root);
            }
            flyout.show();
            historyViewport.ifPresent(viewport -> viewport.update(rendered, descriptor.content()));
            sections.onPanelRegistered(panelId);
        } catch (RuntimeException failure) {
            closed.set(true);
            sectionChanges.close();
            stableContentRoots.remove(flyout);
            flyout.close();
            throw failure;
        }

        return new PanelHandle() {
            @Override
            public void activate() {
                onEdt(() -> {
                    if (!closed.get() && generation == hostGeneration && (generation == Long.MIN_VALUE || hostActive)) {
                        flyout.show();
                    }
                    return null;
                });
            }

            @Override
            public void floatPanel() {
                activate();
            }

            @Override
            public void updateContent(final EmbeddedPanelContributionDescriptor next) {
                onEdt(() -> {
                    if (!closed.get() && generation == hostGeneration && (generation == Long.MIN_VALUE || hostActive)) {
                        updateFlyoutContent(root, next, historyViewport);
                        current.set(next);
                    }
                    return null;
                });
            }

            @Override
            public void close() {
                if (closed.compareAndSet(false, true)) {
                    sectionChanges.close();
                    onEdtEventually(() -> {
                        sections.onPanelRemoved(panelId);
                        stableContentRoots.remove(flyout);
                        flyout.close();
                    });
                }
            }
        };
    }

    private void updateFlyoutContent(
            final JPanel root,
            final EmbeddedPanelContributionDescriptor descriptor,
            final Optional<HistoryPanelViewport> historyViewport) {
        final JComponent previous = (JComponent) root.getComponent(0);
        final EmbeddedPanelId panelId = new EmbeddedPanelId(descriptor.contributionId());
        final var sections = PanelCollapsibleContentCoordinator.shared();
        final JComponent next = SwingPanelViewRenderer.update(
                previous,
                sections.merge(panelId, descriptor.content()),
                routedAction(actionRouter, sections.actionOwners(panelId), descriptor.pluginId()),
                locale.get(),
                iconResolver,
                ignored -> Optional.empty());
        if (next != previous) {
            next.setName(previous.getName());
            root.remove(previous);
            root.add(next, BorderLayout.CENTER);
            root.revalidate();
            root.repaint();
        }
        historyViewport.ifPresent(viewport -> viewport.update(next, descriptor.content()));
    }

    private PanelHandle install(
            final EmbeddedPanelContributionDescriptor descriptor,
            final BiConsumer<String, Optional<UiActionEvent>> action) {
        synchronized (stableContentRoots) {
            if (hostGeneration != Long.MIN_VALUE) {
                requireActiveHost(hostGeneration);
            }
        }
        final NativeDock dock = dockOps.resolveDock();
        final String nativeId = CUSTOM_PALETTE_PREFIX + descriptor.pluginId() + ":" + descriptor.contributionId();
        final Object paletteId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, nativeId);
        final boolean alreadyRegistered = dockOps.isPaletteRegistered(dock, paletteId);
        final NativePanel panel = dockOps.resolveOrCreatePalette(dock, nativeId, descriptor.title());
        final Object palette = panel.palette();

        panels.put(palette, panel);
        final EmbeddedPanelId panelId = new EmbeddedPanelId(descriptor.contributionId());
        final AtomicBoolean closed = new AtomicBoolean();
        final long installedGeneration = hostGeneration;
        final AtomicReference<EmbeddedPanelContributionDescriptor> currentDescriptor =
                new AtomicReference<>(descriptor);
        final AtomicReference<JPanel> contentRoot = new AtomicReference<>();
        final Optional<HistoryPanelViewport> historyViewport = HistoryPanelViewport.forPanel(descriptor);
        final Registration sectionChanges = PanelCollapsibleContentCoordinator.shared()
                .onContentChanged(
                        panelId,
                        () -> SwingUtilities.invokeLater(() -> {
                            if (closed.get()
                                    || installedGeneration != hostGeneration
                                    || (installedGeneration != Long.MIN_VALUE && !hostActive)) return;
                            refreshContent(contentRoot.get(), currentDescriptor.get(), historyViewport);
                        }));
        final AtomicReference<WindowMenuItem> windowMenuItemRef = new AtomicReference<>();
        JPanel stableContentRoot = null;
        try {
            final JComponent renderedContent = buildContentRoot(descriptor);
            stableContentRoot = new JPanel(new BorderLayout());
            stableContentRoot.add(renderedContent, BorderLayout.CENTER);
            contentRoot.set(stableContentRoot);
            synchronized (stableContentRoots) {
                if (hostGeneration != Long.MIN_VALUE) {
                    requireActiveHost(hostGeneration);
                }
                stableContentRoots.put(palette, stableContentRoot);
            }
            dockOps.attachAndShowPalette(
                    panel,
                    stableContentRoot,
                    alreadyRegistered,
                    () -> windowMenuItemRef.set(windowMenuBridge.installWindowMenuItem(
                            dock,
                            descriptor.title(),
                            nativeId + ":window-menu",
                            panel.paletteId(),
                            palette,
                            () -> requestActivation(dock, palette, panel.paletteId(), closed),
                            paletteDragGuard::attach)));
            if (descriptor.floatingByDefault()) {
                floatingBridge.floatPanel(nativePanel(palette));
            }
            dockOps.refresh(dock);
            historyViewport.ifPresent(viewport -> viewport.update(renderedContent, descriptor.content()));
            PanelCollapsibleContentCoordinator.shared().onPanelRegistered(panelId);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: panel cleanup runs before rethrow with fatal prioritized
            Throwable toThrow = failure;
            closed.set(true);
            sectionChanges.close();
            final WindowMenuItem installedItem = windowMenuItemRef.get();
            final FloatingPanel floating = floatingBridge.removeFloating(palette);
            stableContentRoots.remove(palette);
            panels.remove(palette);
            try {
                dockOps.cleanupPalette(
                        panel,
                        () -> floatingBridge.dockFloatingPanel(floating),
                        () -> windowMenuBridge.removeWindowMenuItem(installedItem),
                        true);
            } catch (Throwable cleanupFailure) {
                // @containment-exempt: closePanel failures merged with fatal prioritized
                toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
            }
            throw FatalErrors.propagate(toThrow);
        }

        final JPanel installedStableContentRoot = Objects.requireNonNull(stableContentRoot, "stable content root");
        final WindowMenuItem installedWindowMenuItem =
                Objects.requireNonNull(windowMenuItemRef.get(), "window menu item");
        return new PanelHandle() {
            @Override
            public void activate() {
                if (closed.get()) {
                    throw new IllegalStateException("embedded panel is closed");
                }
                requestActivation(dock, palette, panel.paletteId(), closed);
            }

            @Override
            public void floatPanel() {
                if (closed.get()) {
                    throw new IllegalStateException("embedded panel is closed");
                }
                onEdt(() -> {
                    floatingBridge.floatPanel(nativePanel(palette));
                    return null;
                });
            }

            @Override
            public void updateContent(final EmbeddedPanelContributionDescriptor next) {
                if (closed.get()) {
                    throw new IllegalStateException("embedded panel is closed");
                }
                onEdt(() -> {
                    if (closed.get()) return null;
                    refreshContent(installedStableContentRoot, next, historyViewport);
                    currentDescriptor.set(next);
                    return null;
                });
            }

            @Override
            public void close() {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                sectionChanges.close();
                onEdtEventually(() -> {
                    PanelCollapsibleContentCoordinator.shared().onPanelRemoved(panelId);
                    panels.remove(palette);
                    stableContentRoots.remove(palette);
                    final FloatingPanel floating = floatingBridge.removeFloating(palette);
                    dockOps.cleanupPalette(
                            panel,
                            () -> floatingBridge.dockFloatingPanel(floating),
                            () -> windowMenuBridge.removeWindowMenuItem(installedWindowMenuItem),
                            false);
                });
            }
        };
    }

    private void refreshContent(
            final JPanel root,
            final EmbeddedPanelContributionDescriptor descriptor,
            final Optional<HistoryPanelViewport> historyViewport) {
        final JComponent next = buildContentRoot(descriptor);
        final Component previous = root.getComponent(0);
        root.add(next, BorderLayout.CENTER);
        root.remove(previous);
        root.revalidate();
        root.repaint();
        historyViewport.ifPresent(viewport -> viewport.update(next, descriptor.content()));
    }

    @Override
    public Registration bindPanelTabMenus(final PanelTabMenuCoordinator coordinator) {
        Objects.requireNonNull(coordinator, "coordinator");
        return coordinator.bindHost(contributions -> NativeDockTabPopupBridge.install((menu, palette) -> onEdt(() -> {
            augmentNativeTabMenu(menu, palette, contributions);
            return null;
        })));
    }

    private void augmentNativeTabMenu(
            final Object menu, final Object palette, final List<PanelTabMenuContribution> contributions) {
        final String context = floatingBridge.isFloating(palette) ? "panel.floating" : "panel.docked";
        contributions.stream()
                .filter(value -> value.contribution().context().equals(context))
                .filter(value ->
                        value.contribution().operation() == ContextMenuRegistry.Operation.TOGGLE_PANEL_FLOATING)
                .sorted(Comparator.comparingInt(value -> value.contribution().priority()))
                .forEach(value -> windowMenuBridge.appendTabPopupMenuItem(
                        menu, value.contribution().label(), () -> routePanelTabAction(value, palette)));
    }

    void routePanelTabAction(final PanelTabMenuContribution contribution, final Object palette) {
        if (palette == null || !hostActive || contribution.hostGeneration() != hostGeneration) {
            return;
        }
        final boolean floating = floatingBridge.isFloating(palette);
        final NativePanel panel = nativePanel(palette);
        final PanelTabSelection selection =
                new PanelTabSelection(contribution.hostGeneration(), String.valueOf(panel.paletteId()), floating);
        actionRouter.invoke(
                contribution.pluginId(), contribution.contribution().actionId(), new PanelTabActionContext(selection));
    }

    private record PanelTabActionContext(PanelTabSelection selection) implements ActionRegistry.ActionContext {
        @Override
        public Optional<PanelTabSelection> panelTabSelection() {
            return Optional.of(selection);
        }
    }

    private NativePanel nativePanel(final Object palette) {
        final NativePanel existing = panels.get(palette);
        if (existing != null) {
            return existing;
        }
        final Object paletteId = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, palette);
        if (paletteId == null) {
            throw new IllegalStateException("Cubism palette identity is unavailable");
        }
        final NativePanel created = new NativePanel(dockOps.resolveDock(), palette, paletteId);
        panels.put(palette, created);
        return created;
    }

    /** Runtime action entry point; selection is validated before native lookup. */
    public void togglePanelFloating(final PanelTabSelection selection) {
        Objects.requireNonNull(selection, "selection");
        onEdt(() -> {
            requireActiveHost(selection.hostGeneration());
            final NativePanel panel = panels.values().stream()
                    .filter(candidate -> selection.panelId().equals(String.valueOf(candidate.paletteId())))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("panel-tab selection is stale"));
            floatingBridge.toggleFloating(panel);
            return null;
        });
    }

    private JComponent buildContentRoot(final EmbeddedPanelContributionDescriptor descriptor) {
        final JComponent[] holder = new JComponent[1];
        onEdt(() -> {
            final EmbeddedPanelId panelId = new EmbeddedPanelId(descriptor.contributionId());
            final PanelView viewContent =
                    PanelCollapsibleContentCoordinator.shared().merge(panelId, descriptor.content());
            final Map<String, String> actionOwners =
                    PanelCollapsibleContentCoordinator.shared().actionOwners(panelId);
            final JComponent panel = SwingPanelViewRenderer.render(
                    viewContent,
                    routedAction(actionRouter, actionOwners, descriptor.pluginId()),
                    locale.get(),
                    iconResolver);
            panel.setName(CUSTOM_PALETTE_PREFIX + descriptor.pluginId() + ":" + descriptor.contributionId());
            holder[0] = panel;
            return null;
        });
        return holder[0];
    }

    boolean isDockBoxInWorkspaceTree(final Object workspace, final Object box) {
        return dockOps.isDockBoxInWorkspaceTree(workspace, box);
    }

    /** Handles the exact palette-frame disposal callback after the host has detached the frame. */
    public void onFloatingFrameDisposed(final Object frame) {
        floatingBridge.onFloatingFrameDisposed(frame, () -> hostActive, () -> hostGeneration);
    }

    /** Handles the floating-tab close button callback. */
    public boolean onFloatingTabCloseRequested(final Object palette) {
        if (palette == null) {
            return false;
        }
        return onEdt(() -> hostActive && floatingBridge.dockClosedFloatingTab(palette, this::nativePanel));
    }

    static boolean recentFloatSuppressesMerge(
            final Map<Object, Long> floatMillis,
            final List<FloatingFrameLifecycle.Entry> entries,
            final long nowMillis) {
        final List<FloatingEntry> mapped = entries.stream()
                .map(entry -> new FloatingEntry(entry.palette(), entry.siblingAnchor(), entry.originalBox()))
                .toList();
        return NativeFloatingPanelBridge.recentFloatSuppressesMerge(floatMillis, mapped, nowMillis);
    }

    Long lastFloatMillisForTest(final Object palette) {
        return floatingBridge.lastFloatMillisForTest(palette);
    }

    void noteFloatForTest(final Object palette, final long atMillis) {
        floatingBridge.noteFloatForTest(palette, atMillis);
    }

    private void requireActiveHost(final long expectedGeneration) {
        if (!hostActive || hostGeneration != expectedGeneration) {
            throw new IllegalStateException("embedded-panel host binding is no longer active");
        }
    }

    private void requestActivation(
            final NativeDock dock, final Object palette, final Object paletteId, final AtomicBoolean closed) {
        runOnEdtLater(() -> {
            if (closed.get()) {
                return;
            }
            dockOps.showPaletteInWorkspace(dock, palette, paletteId);
            dockOps.refresh(dock);
        });
    }

    static void runOnEdtLater(final Runnable operation) {
        Objects.requireNonNull(operation, "operation");
        EdtDispatch.post("embedded-panel EDT post", operation);
    }

    static BiConsumer<String, Optional<UiActionEvent>> routedAction(
            final EditorUiActionRouter router, final Map<String, String> actionOwners, final String defaultPluginId) {
        Objects.requireNonNull(router, "router");
        Objects.requireNonNull(actionOwners, "actionOwners");
        Objects.requireNonNull(defaultPluginId, "defaultPluginId");
        return (actionId, event) ->
                router.invoke(actionOwners.getOrDefault(actionId, defaultPluginId), actionId, event);
    }

    static void closePanel(final Runnable... operations) {
        NativeWorkspaceDockOperations.closePanel(operations);
    }

    private static <T> T onEdt(final Operation<T> operation) {
        return EdtDispatch.call("embedded-panel EDT operation", operation::run);
    }

    private static void onEdtEventually(final Runnable operation) {
        EdtDispatch.runEventually("embedded-panel EDT removal", operation);
    }

    @FunctionalInterface
    private interface Operation<T> {
        T run();
    }
}

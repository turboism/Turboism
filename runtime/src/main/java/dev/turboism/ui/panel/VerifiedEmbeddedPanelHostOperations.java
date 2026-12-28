package dev.turboism.ui.panel;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.profile.CubismPaletteHostProfile;
import dev.turboism.mapping.verification.UiEmbeddedPanelAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.EmbeddedPanelId;
import dev.turboism.sdk.ui.PaletteFlyoutRequest;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.context.PanelTabSelection;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.ui.action.EditorUiActionRouter;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.host.SharedViewStateAdapter;
import java.awt.BorderLayout;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.SwingUtilities;

/** Exact-version Cubism embedded-panel operations restricted to verified aliases. */
public final class VerifiedEmbeddedPanelHostOperations implements EmbeddedPanelHostOperations {

    private static final Set<String> WINDOW_MENU_LABELS = Set.of("Window", "ウィンドウ", "视窗", "視窗", "窗口", "창");
    private static final long FLOAT_RESET_SUPPRESS_MILLIS = 1_500L;
    private static final String CUSTOM_PALETTE_PREFIX = "turboism:";
    private static final String PALETTE_GET_NAME_METHOD = "getName";
    private static final String PALETTE_GET_PANEL_METHOD = hostSymbol("cpmPalette.getPanel");
    private static final int FLYOUT_HEADER_GAP = 4;

    private final VerifiedMemberResolver resolver;
    private final DockTreeTraversal traversal;
    private final dev.turboism.ui.action.EditorUiActionRouter actionRouter;
    private final Map<Object, NativePanel> panels = new IdentityHashMap<>();
    private final Map<Object, JPanel> stableContentRoots =
            java.util.Collections.synchronizedMap(new IdentityHashMap<>());
    private final Map<Object, FloatingPanel> floatingPanels = new IdentityHashMap<>();
    private final Map<JComponent, SharedComponentPortal> sharedPortals = new IdentityHashMap<>();
    private final Set<String> observedNativePaletteIds = new java.util.LinkedHashSet<>();
    // Cleared from invalidateHost() off the EDT, so unlike floatingPanels this map is
    // synchronized; every read/iteration must hold its monitor.
    private final Map<Object, Long> lastFloatMillis = java.util.Collections.synchronizedMap(new IdentityHashMap<>());
    private final FloatingFrameLifecycle floatingFrameLifecycle = new FloatingFrameLifecycle();
    private final PaletteDragGuard paletteDragGuard = new PaletteDragGuard();
    private final VerticalToolbarFlyout.SharedHost sharedFlyoutHost = new VerticalToolbarFlyout.SharedHost();
    private volatile long hostGeneration = Long.MIN_VALUE;
    private final java.util.function.Supplier<java.util.Locale> locale;
    private final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver;
    private volatile SharedViewStateAdapterFactory viewStateAdapterFactory;
    private volatile boolean hostActive;

    /**
     * Creates a new {@code VerifiedEmbeddedPanelHostOperations} instance.
     *
     * @param resolver the resolver
     * @param actionRouter the action router
     */
    public VerifiedEmbeddedPanelHostOperations(
            final VerifiedMemberResolver resolver, final dev.turboism.ui.action.EditorUiActionRouter actionRouter) {
        this(resolver, actionRouter, dev.turboism.i18n.CubismHostLocale::resolve);
    }

    /**
     * Creates a new {@code VerifiedEmbeddedPanelHostOperations} instance.
     *
     * @param resolver the resolver
     * @param actionRouter the action router
     * @param locale the locale
     */
    public VerifiedEmbeddedPanelHostOperations(
            final VerifiedMemberResolver resolver,
            final dev.turboism.ui.action.EditorUiActionRouter actionRouter,
            final java.util.Locale locale) {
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
            final dev.turboism.ui.action.EditorUiActionRouter actionRouter,
            final java.util.function.Supplier<java.util.Locale> locale) {
        this(resolver, actionRouter, locale, (reference, disabled) -> Optional.empty());
    }

    /**
     * Creates a new {@code VerifiedEmbeddedPanelHostOperations} instance.
     *
     * @param resolver the resolver
     * @param actionRouter the action router
     * @param locale the locale
     * @param iconResolver the icon resolver
     */
    public VerifiedEmbeddedPanelHostOperations(
            final VerifiedMemberResolver resolver,
            final dev.turboism.ui.action.EditorUiActionRouter actionRouter,
            final java.util.Locale locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        this(resolver, actionRouter, fixedLocale(locale), iconResolver);
    }

    /**
     * Creates operations with a render-time locale supplier and an icon resolver.
     *
     * @param resolver the resolver
     * @param actionRouter the action router
     * @param locale the locale
     * @param iconResolver the icon resolver
     */
    public VerifiedEmbeddedPanelHostOperations(
            final VerifiedMemberResolver resolver,
            final dev.turboism.ui.action.EditorUiActionRouter actionRouter,
            final java.util.function.Supplier<java.util.Locale> locale,
            final BiFunction<UiIconRef, Boolean, Optional<Icon>> iconResolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.traversal = new DockTreeTraversal(resolver);
        this.actionRouter = Objects.requireNonNull(actionRouter, "actionRouter");
        this.locale = Objects.requireNonNull(locale, "locale");
        this.iconResolver = Objects.requireNonNull(iconResolver, "iconResolver");
    }

    private static java.util.function.Supplier<java.util.Locale> fixedLocale(final java.util.Locale locale) {
        final java.util.Locale required = Objects.requireNonNull(locale, "locale");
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
        // Invalidate and clear under the same small lock used by refresh/install snapshots. This
        // must not dispatch synchronously to the EDT: a queued host operation may be waiting on
        // that thread, and invalidation is the lifecycle fence that must release it.
        synchronized (stableContentRoots) {
            hostActive = false;
            // A connection may be disposed before its provider registration gets a chance to close
            // every handle. Drop refresh roots here as the final lifecycle boundary; handles remain
            // idempotently closeable and cannot resurrect a disposed presentation.
            stableContentRoots.clear();
            lastFloatMillis.clear();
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
                    // An optional icon/theme refresh must not take down an otherwise healthy host.
                    dev.turboism.runtime.log.RuntimeDiagnostics.error(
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
        // No speculative native hook is installed. A future verified lifecycle callback may invoke this.
        return () -> {};
    }

    /** Removes empty dock palette boxes from the current workspace split tree. */
    public void cleanEmptyDocks() {
        cleanEmptyDocks(hostGeneration);
    }

    void cleanEmptyDocks(final long expectedGeneration) {
        // Pruning empty dock boxes is idempotent cleanup: under a wedged EDT the task
        // stays queued and re-validates the host generation when it eventually runs.
        onEdtEventually(() -> {
            requireActiveHost(expectedGeneration);
            final NativeDock dock = resolveDock();
            final Object workspace = currentWorkspace(dock);
            final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
            if (rootContainer == null) {
                throw new IllegalStateException("Cubism workspace root container is unavailable");
            }
            final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
            if (rootComponent == null) {
                throw new IllegalStateException("Cubism workspace root component is unavailable");
            }
            pruneEmptyBoxes(rootComponent);
            resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_VERIFY_CLEANUP, dock.paletteManager());
            refresh(dock);
        });
    }

    /**
     * Recursively removes empty palette boxes and split branches.
     * The root component itself is never removed; singleton branches stay intact because
     * no verified reparent operation exists.
     */
    void pruneEmptyBoxes(final Object component) {
        traversal.pruneEmptyBoxes(component);
    }

    /**
     * Lists all native and custom palette tabs docked in the current workspace.
     *
     * @return the list palette tabs
     */
    public List<PaletteTabInfo> listPaletteTabs() {
        return onEdt(() -> {
            final long generation = hostGeneration;
            if (generation != Long.MIN_VALUE && !hostActive) {
                return List.of();
            }
            final NativeDock dock = resolveDock();
            final Object workspace = currentWorkspace(dock);
            final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
            if (rootContainer == null) {
                return List.of();
            }
            final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
            if (rootComponent == null) {
                return List.of();
            }
            final Map<String, PaletteTabInfo> discovered = new LinkedHashMap<>();
            traversal.walkComponents(rootComponent, paletteBox -> {
                final Object rawPalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, paletteBox);
                if (!(rawPalettes instanceof List<?> palettes)) {
                    return;
                }
                for (final Object palette : palettes) {
                    if (palette == null) {
                        continue;
                    }
                    final Object rawId = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, palette);
                    if (rawId == null) {
                        continue;
                    }
                    final String id = String.valueOf(rawId).trim();
                    if (id.isEmpty() || discovered.containsKey(id)) {
                        continue;
                    }
                    final boolean custom = id.startsWith(CUSTOM_PALETTE_PREFIX);
                    if (!custom) {
                        observedNativePaletteIds.add(id);
                    }
                    addDiscoveredPalette(discovered, id, palette, custom);
                }
            });
            // Keep closed native and active custom palettes discoverable via the palette manager
            // so closing docked tabs never removes them from the vertical flyout strip.
            for (final String candidateId :
                    dev.turboism.mapping.profile.CubismPaletteHostProfile.knownNativePaletteIds()) {
                probePaletteManagerForTab(dock, discovered, candidateId, false);
            }
            for (final String candidateId : observedNativePaletteIds) {
                probePaletteManagerForTab(dock, discovered, candidateId, false);
            }
            for (final NativePanel panel : panels.values()) {
                if (panel == null || panel.paletteId() == null) {
                    continue;
                }
                final String id = String.valueOf(panel.paletteId()).trim();
                if (id.isEmpty() || discovered.containsKey(id)) {
                    continue;
                }
                if (panel.palette() != null) {
                    addDiscoveredPalette(discovered, id, panel.palette(), true);
                } else {
                    probePaletteManagerForTab(dock, discovered, id, true);
                }
            }
            return List.copyOf(discovered.values());
        });
    }

    private void probePaletteManagerForTab(
            final NativeDock dock,
            final Map<String, PaletteTabInfo> discovered,
            final String paletteId,
            final boolean custom) {
        if (paletteId == null || paletteId.isEmpty() || discovered.containsKey(paletteId)) {
            return;
        }
        try {
            final Object nativeId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, paletteId);
            final Object palette =
                    resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), nativeId);
            if (palette != null) {
                addDiscoveredPalette(discovered, paletteId, palette, custom);
            }
        } catch (RuntimeException ignored) {
            // Skip unavailable palettes when probing closed entries.
        }
    }

    private static void addDiscoveredPalette(
            final Map<String, PaletteTabInfo> discovered, final String id, final Object palette, final boolean custom) {
        final String title = readPaletteTitle(palette, id);
        discovered.put(
                id,
                new PaletteTabInfo(
                        id,
                        title,
                        custom,
                        dev.turboism.mapping.profile.CubismPaletteHostProfile.classifyPaletteKind(id, custom)));
    }

    /**
     * Borrows a live workspace palette component into the shared vertical-toolbar flyout.
     *
     * <p>Closing the returned registration or opening another flyout occupant returns the live
     * component to its original dock container so native tabs and flyouts stay in real-time sync.</p>
     *
     * @param pluginId the plugin id
     * @param request the request
     * @return the open palette flyout
     */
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
            final NativeDock dock = resolveDock();
            final Object palette = resolvePaletteById(dock, request.paletteId());
            if (palette == null) {
                throw new IllegalStateException("Cubism palette is unavailable: " + request.paletteId());
            }
            final String title = readPaletteTitle(palette, request.paletteId());
            final PaletteTabInfo.Kind kind = paletteKind(request.paletteId());
            final JComponent liveContent = resolvePaletteContent(palette);
            final SharedViewStateAdapterFactory adapterFactory = viewStateAdapterFactory;
            final java.util.function.Supplier<SharedViewStateAdapter> viewStateAdapterSupplier = () ->
                    adapterFactory == null ? null : adapterFactory.create(kind, liveContent, !request.syncFilter());
            return mountNativePaletteOrBorrow(
                    anchor,
                    title,
                    kind,
                    liveContent,
                    () -> {
                        final Object workspace = currentWorkspace(dock);
                        final Object sourceBox =
                                resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, workspace, palette);
                        final Object paletteId = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, palette);
                        final Runnable reselectSource = (sourceBox != null && paletteId != null)
                                ? () -> resolver.invoke(
                                        UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, sourceBox, paletteId)
                                : null;
                        final String cardKey = paletteId != null ? String.valueOf(paletteId) : request.paletteId();
                        return new BorrowFallback(cardKey, reselectSource);
                    },
                    request.syncScrollPosition(),
                    request.syncSelection(),
                    request.syncExpandState(),
                    viewStateAdapterSupplier);
        });
    }

    /**
     * Mounts a widget-agnostic shared view wrapper pointing to the live native or plugin palette
     * component so the dock tab and sidebar flyout coexist and stay synchronized.
     */
    Registration mountNativePaletteOrBorrow(
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
            final String title,
            final PaletteTabInfo.Kind kind,
            final JComponent liveContent,
            final java.util.function.Supplier<BorrowFallback> fallbackSupplier) {
        return mountNativePaletteOrBorrow(
                anchor, title, kind, liveContent, fallbackSupplier, false, true, true, () -> null);
    }

    Registration mountNativePaletteOrBorrow(
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
            final String title,
            final PaletteTabInfo.Kind kind,
            final JComponent liveContent,
            final java.util.function.Supplier<BorrowFallback> fallbackSupplier,
            final boolean syncScrollPosition) {
        return mountNativePaletteOrBorrow(
                anchor, title, kind, liveContent, fallbackSupplier, syncScrollPosition, true, true, () -> null);
    }

    Registration mountNativePaletteOrBorrow(
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
            final String title,
            final PaletteTabInfo.Kind kind,
            final JComponent liveContent,
            final java.util.function.Supplier<BorrowFallback> fallbackSupplier,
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
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
            final String title,
            final PaletteTabInfo.Kind kind,
            final JComponent liveContent,
            final java.util.function.Supplier<BorrowFallback> fallbackSupplier,
            final boolean syncScrollPosition,
            final boolean syncSelection,
            final boolean syncExpandState,
            final java.util.function.Supplier<SharedViewStateAdapter> viewStateAdapterSupplier) {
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
        final boolean custom = paletteId.startsWith(CUSTOM_PALETTE_PREFIX);
        return CubismPaletteHostProfile.classifyPaletteKind(paletteId, custom);
    }

    /** Reports whether a palette identifier names the native Cubism parameter palette. */
    static boolean isNativeParameterPalette(final String paletteId) {
        return paletteKind(paletteId) == PaletteTabInfo.Kind.PARAMETER;
    }

    /** Builds the shared flyout header, collapse button, and content body. */
    private static FlyoutShell createFlyoutShell(
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
            final String title,
            final JComponent content,
            final AtomicReference<VerticalToolbarFlyout> flyoutRef) {
        final javax.swing.JButton collapseButton =
                new javax.swing.JButton(dev.turboism.ui.toolbar.RightDockPanel.COLLAPSE_GLYPH);
        collapseButton.setFocusable(false);
        collapseButton.setBorderPainted(false);
        collapseButton.setContentAreaFilled(false);
        collapseButton.setOpaque(false);
        collapseButton.setMargin(new java.awt.Insets(0, 4, 0, 4));
        collapseButton.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        collapseButton.addActionListener(ignored -> {
            final boolean toggledByDock = dev.turboism.ui.toolbar.RightDockPanel.findFor(anchor.component())
                    .map(dock -> dock.triggerTabForAnchor(anchor.component()))
                    .orElse(false);
            if (!toggledByDock) {
                final VerticalToolbarFlyout active = flyoutRef.get();
                if (active != null) {
                    active.close();
                }
            }
        });

        final JPanel header = new JPanel(new BorderLayout(FLYOUT_HEADER_GAP, FLYOUT_HEADER_GAP));
        header.putClientProperty(VerticalToolbarFlyout.FLYOUT_HEADER_PROPERTY, Boolean.TRUE);
        header.setOpaque(false);
        header.add(new JLabel(title), BorderLayout.WEST);
        header.add(collapseButton, BorderLayout.EAST);
        header.add(new JSeparator(), BorderLayout.SOUTH);
        header.setBorder(BorderFactory.createEmptyBorder(0, 0, FLYOUT_HEADER_GAP, 0));

        final JPanel body = new JPanel(new BorderLayout());
        body.setOpaque(false);
        body.add(content, BorderLayout.CENTER);
        content.setVisible(true);

        final JPanel shell = new JPanel(new BorderLayout());
        shell.setOpaque(false);
        shell.add(header, BorderLayout.NORTH);
        shell.add(body, BorderLayout.CENTER);
        return new FlyoutShell(shell, body);
    }

    private record FlyoutShell(JPanel root, JPanel body) {}

    /** Test seam exercising live palette borrow/restore inside the shared flyout host. */
    Registration mountBorrowedPalette(
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
            final String title,
            final JComponent liveContent) {
        return mountBorrowedPalette(anchor, title, liveContent, null, null);
    }

    Registration mountBorrowedPalette(
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
            final String title,
            final JComponent liveContent,
            final String cardKey,
            final Runnable reselectSource) {
        return mountBorrowedPalette(anchor, title, liveContent, cardKey, reselectSource, false, null);
    }

    Registration mountBorrowedPalette(
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
            final String title,
            final JComponent liveContent,
            final String cardKey,
            final Runnable reselectSource,
            final boolean syncScrollPosition) {
        return mountBorrowedPalette(
                anchor, title, liveContent, cardKey, reselectSource, syncScrollPosition, true, true, () -> null);
    }

    Registration mountBorrowedPalette(
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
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
            final dev.turboism.ui.toolbar.VerifiedVerticalToolbarHostOperations.FlyoutAnchor anchor,
            final String title,
            final JComponent liveContent,
            final String cardKey,
            final Runnable reselectSource,
            final boolean syncScrollPosition,
            final boolean syncSelection,
            final boolean syncExpandState,
            final java.util.function.Supplier<SharedViewStateAdapter> viewStateAdapterSupplier) {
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
        final FlyoutShell frame = createFlyoutShell(anchor, title, flyoutView, flyoutRef);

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

    private Object resolvePaletteById(final NativeDock dock, final String paletteId) {
        final Object nativeId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, paletteId);
        final Object direct =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), nativeId);
        if (direct != null) {
            return direct;
        }
        final Object workspace = currentWorkspace(dock);
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            return null;
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            return null;
        }
        final Object[] found = new Object[1];
        traversal.walkComponents(rootComponent, paletteBox -> {
            if (found[0] != null) {
                return;
            }
            final Object rawPalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, paletteBox);
            if (!(rawPalettes instanceof List<?> palettes)) {
                return;
            }
            for (final Object candidate : palettes) {
                if (candidate == null) {
                    continue;
                }
                final Object id = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_ID, candidate);
                if (id != null && paletteId.equals(String.valueOf(id))) {
                    found[0] = candidate;
                    return;
                }
            }
        });
        return found[0];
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
        final NativeDock dock = resolveDock();
        final String nativeId = "turboism:" + descriptor.pluginId() + ":" + descriptor.contributionId();
        final Object paletteId = resolver.construct(UiEmbeddedPanelAliases.PALETTE_ID_CREATE, nativeId);
        final Object existingPalette =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_GET, dock.paletteManager(), paletteId);
        // Cubism retains palette identity across Window-menu hide/close cycles. Reuse that
        // identity during contribution reconciliation instead of adding a duplicate palette.
        final Object palette = existingPalette == null
                ? resolver.construct(UiEmbeddedPanelAliases.PALETTE_CREATE, paletteId, descriptor.title())
                : existingPalette;

        panels.put(palette, new NativePanel(dock, palette, paletteId));
        final EmbeddedPanelId panelId = new EmbeddedPanelId(descriptor.contributionId());
        final AtomicBoolean closed = new AtomicBoolean();
        final long installedGeneration = hostGeneration;
        final AtomicReference<EmbeddedPanelContributionDescriptor> currentDescriptor =
                new AtomicReference<>(descriptor);
        final AtomicReference<JPanel> contentRoot = new AtomicReference<>();
        final Optional<HistoryPanelViewport> historyViewport = HistoryPanelViewport.forPanel(descriptor);
        // Subscribe before the first render so a concurrent plugin contribution cannot
        // fall into a gap between rendering the content and installing the listener.
        final Registration sectionChanges = PanelCollapsibleContentCoordinator.shared()
                .onContentChanged(
                        panelId,
                        () -> SwingUtilities.invokeLater(() -> {
                            if (closed.get()
                                    || installedGeneration != hostGeneration
                                    || (installedGeneration != Long.MIN_VALUE && !hostActive)) return;
                            refreshContent(contentRoot.get(), currentDescriptor.get(), historyViewport);
                        }));
        WindowMenuItem windowMenuItem = null;
        JPanel stableContentRoot = null;
        try {
            final JComponent renderedContent = buildContentRoot(descriptor);
            // The native palette keeps one stable layout-neutral wrapper for its whole
            // lifetime; refresh swaps the wrapper's single child, so the host container
            // and any floating window are never rebuilt and layout-specific renderer
            // roots are never nested inside one another.
            stableContentRoot = new JPanel(new BorderLayout());
            stableContentRoot.add(renderedContent, BorderLayout.CENTER);
            contentRoot.set(stableContentRoot);
            synchronized (stableContentRoots) {
                if (hostGeneration != Long.MIN_VALUE) {
                    requireActiveHost(hostGeneration);
                }
                stableContentRoots.put(palette, stableContentRoot);
            }
            final Object content = resolver.construct(UiEmbeddedPanelAliases.SWING_CONTAINER_CREATE, stableContentRoot);
            resolver.invoke(UiEmbeddedPanelAliases.PALETTE_SET_PANEL, palette, content, 340, 300);

            // The Window-menu check item and its paletteMenuMap entry must exist before
            // addPalette/setPaletteVisible: native updateWindowMenuItem runs at the end of
            // setPaletteVisible (and on workspace switch/serialization) and iterates the
            // palette list against the map. An unregistered palette crashes DEVELOPER_MODE
            // builds (RuntimeException "Illegal state :_") and is silently skipped otherwise.
            windowMenuItem = installWindowMenuItem(
                    dock,
                    descriptor.title(),
                    nativeId + ":window-menu",
                    paletteId,
                    palette,
                    () -> requestActivation(dock, palette, paletteId, closed));
            if (existingPalette == null) {
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_ADD, dock.paletteManager(), palette);
            }
            // Dock into the first existing workspace palette box (native getFirstPaletteBox
            // semantics) so a custom tab reuses the current dock column instead of opening a
            // new one; only a workspace without any box runs the native new-column path.
            showPaletteInWorkspace(dock, palette, paletteId);
            if (descriptor.floatingByDefault()) {
                // Present the pane as a floating window in the same EDT batch as the
                // install, so the user never sees a docked intermediate state. Runs
                // only after the synchronous workspace attachment: floatPanel resolves
                // the palette's source box, which exists only once showPaletteInWorkspace
                // attached the palette to the workspace.
                floatPanel(nativePanel(palette));
            }
            // Runs native updateWindowMenuItem after the palette is shown so the host
            // derives the initial check state (visible palette => checked menu item).
            refresh(dock);
            historyViewport.ifPresent(viewport -> viewport.update(renderedContent, descriptor.content()));
            // Register only after every native install step succeeds so failure cleanup covers the
            // complete construction, including the shared content-coordinator state.
            PanelCollapsibleContentCoordinator.shared().onPanelRegistered(panelId);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: panel cleanup runs before rethrow with fatal prioritized
            Throwable toThrow = failure;
            closed.set(true);
            sectionChanges.close();
            final WindowMenuItem installedItem = windowMenuItem;
            final FloatingPanel floating = floatingPanels.remove(palette);
            lastFloatMillis.remove(palette);
            closed.set(true);
            stableContentRoots.remove(palette);
            panels.remove(palette);
            try {
                closePanel(
                        () -> dockFloatingPanel(floating),
                        () -> removeWindowMenuItem(installedItem),
                        () -> removePaletteFromWorkspace(dock, palette),
                        () -> resolver.invoke(
                                UiEmbeddedPanelAliases.PALETTE_MANAGER_CLOSE, dock.paletteManager(), paletteId),
                        () -> refresh(dock));
            } catch (Throwable cleanupFailure) {
                // @containment-exempt: closePanel failures merged with fatal prioritized
                toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
            }
            throw FatalErrors.propagate(toThrow);
        }

        final JPanel installedStableContentRoot = Objects.requireNonNull(stableContentRoot, "stable content root");
        final WindowMenuItem installedWindowMenuItem = Objects.requireNonNull(windowMenuItem, "window menu item");
        return new PanelHandle() {
            @Override
            public void activate() {
                if (closed.get()) {
                    throw new IllegalStateException("embedded panel is closed");
                }
                requestActivation(dock, palette, paletteId, closed);
            }

            @Override
            public void floatPanel() {
                if (closed.get()) {
                    throw new IllegalStateException("embedded panel is closed");
                }
                onEdt(() -> {
                    VerifiedEmbeddedPanelHostOperations.this.floatPanel(nativePanel(palette));
                    return null;
                });
            }

            @Override
            public void updateContent(final EmbeddedPanelContributionDescriptor descriptor) {
                if (closed.get()) {
                    throw new IllegalStateException("embedded panel is closed");
                }
                onEdt(() -> {
                    if (closed.get()) return null;
                    refreshContent(installedStableContentRoot, descriptor, historyViewport);
                    currentDescriptor.set(descriptor);
                    return null;
                });
            }

            @Override
            public void close() {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                sectionChanges.close();
                // Removal stays queued through an acceptance timeout so a disabled plugin
                // never leaves an orphaned palette behind.
                onEdtEventually(() -> {
                    PanelCollapsibleContentCoordinator.shared().onPanelRemoved(panelId);
                    panels.remove(palette);
                    stableContentRoots.remove(palette);
                    final FloatingPanel floating = floatingPanels.remove(palette);
                    lastFloatMillis.remove(palette);
                    closePanel(
                            () -> dockFloatingPanel(floating),
                            () -> removePaletteFromWorkspace(dock, palette),
                            () -> resolver.invoke(
                                    UiEmbeddedPanelAliases.PALETTE_MANAGER_CLOSE, dock.paletteManager(), paletteId),
                            () -> removeWindowMenuItem(installedWindowMenuItem),
                            () -> refresh(dock));
                });
            }
        };
    }

    private void refreshContent(
            final JPanel root,
            final EmbeddedPanelContributionDescriptor descriptor,
            final Optional<HistoryPanelViewport> historyViewport) {
        // Retain the native palette and its floating window; never leave the wrapper empty.
        final JComponent next = buildContentRoot(descriptor);
        final java.awt.Component previous = root.getComponent(0);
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
        final boolean floating = floatingPanels.containsKey(palette);
        final String context = floating ? "panel.floating" : "panel.docked";
        contributions.stream()
                .filter(value -> value.contribution().context().equals(context))
                .filter(value -> value.contribution().operation()
                        == dev.turboism.sdk.ui.context.ContextMenuRegistry.Operation.TOGGLE_PANEL_FLOATING)
                .sorted(java.util.Comparator.comparingInt(
                        value -> value.contribution().priority()))
                .forEach(value -> {
                    final Object callback = resolver.createFunctionalConstructorArgumentProxy(
                            UiEmbeddedPanelAliases.MENU_ITEM_CREATE, 2, ignored -> {
                                routePanelTabAction(value, palette);
                                return kotlinUnit();
                            });
                    final Object nativeItem = resolver.construct(
                            UiEmbeddedPanelAliases.MENU_ITEM_CREATE,
                            value.contribution().label(),
                            null,
                            callback);
                    // The tab popup is a com.live2d.ui.menu.k container, not a CMenu;
                    // items are appended through its k#c(CMenuItem) method.
                    resolver.invoke(UiEmbeddedPanelAliases.DOCK_TAB_POPUP_MENU_APPEND, menu, nativeItem);
                });
    }

    /**
     * Routes a panel-tab menu click through the plugin action registry so that
     * permission checks and the plugin-owned handler (framework shell) are exercised,
     * instead of invoking the runtime toggle directly.
     */
    void routePanelTabAction(final PanelTabMenuContribution contribution, final Object palette) {
        if (palette == null || !hostActive || contribution.hostGeneration() != hostGeneration) {
            return;
        }
        final boolean floating = floatingPanels.containsKey(palette);
        final NativePanel panel = nativePanel(palette);
        final PanelTabSelection selection =
                new PanelTabSelection(contribution.hostGeneration(), String.valueOf(panel.paletteId()), floating);
        actionRouter.invoke(
                contribution.pluginId(), contribution.contribution().actionId(), new PanelTabActionContext(selection));
    }

    private record PanelTabActionContext(PanelTabSelection selection)
            implements dev.turboism.sdk.action.ActionRegistry.ActionContext {
        @Override
        public java.util.Optional<PanelTabSelection> panelTabSelection() {
            return java.util.Optional.of(selection);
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
        // Cache every palette we touch so floating/docking stays consistent for
        // native Cubism tabs (parameter, parts, ...) as well as Turboism panels.
        final NativePanel created = new NativePanel(resolveDock(), palette, paletteId);
        panels.put(palette, created);
        return created;
    }

    private void togglePanelFloating(final NativePanel panel) {
        onEdt(() -> {
            if (floatingPanels.containsKey(panel.palette())) {
                dockFloatingPanel(floatingPanels.remove(panel.palette()));
                lastFloatMillis.remove(panel.palette());
            } else {
                floatPanel(panel);
            }
            refresh(panel.dock());
            return null;
        });
    }

    /**
     * Runtime action entry point; selection is validated before native lookup.
     *
     * @param selection the selection
     */
    public void togglePanelFloating(final PanelTabSelection selection) {
        Objects.requireNonNull(selection, "selection");
        onEdt(() -> {
            requireActiveHost(selection.hostGeneration());
            final NativePanel panel = panels.values().stream()
                    .filter(candidate -> selection.panelId().equals(String.valueOf(candidate.paletteId())))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("panel-tab selection is stale"));
            togglePanelFloating(panel);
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
            final String nativeId = "turboism:" + descriptor.pluginId() + ":" + descriptor.contributionId();
            panel.setName(nativeId);
            holder[0] = panel;
            return null;
        });
        return holder[0];
    }

    private void floatPanel(final NativePanel panel) {
        final Object sourceBox = resolver.invoke(
                UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, currentWorkspace(panel.dock()), panel.palette());
        if (sourceBox == null) {
            throw new IllegalStateException("Cubism panel is not docked");
        }
        final Object rawSourcePalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, sourceBox);
        if (!(rawSourcePalettes instanceof List<?> sourcePalettes)) {
            throw new IllegalStateException("Cubism source palette list is unavailable");
        }
        final Object siblingAnchor = sourcePalettes.stream()
                .filter(value -> value != panel.palette())
                .findFirst()
                .orElse(null);
        final Object workspace = currentWorkspace(panel.dock());
        final Object paletteArray = paletteArray(panel.palette());
        final Object ownerWindow = resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_MAIN_FRAME_WINDOW,
                panel.dock().paletteManager());
        final Object floatingBox = resolver.construct(
                UiEmbeddedPanelAliases.PALETTE_BOX_CREATE, panel.dock().paletteManager(), paletteArray);
        final Object frame = resolver.construct(
                UiEmbeddedPanelAliases.PALETTE_FRAME_CREATE, panel.dock().paletteManager(), ownerWindow);
        resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ADD_PALETTE_FRAME, workspace, frame);
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_REMOVE_TAB, sourceBox, panel.palette());
        resolver.invoke(
                UiEmbeddedPanelAliases.ROOT_SET_COMPONENT,
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_FRAME_ROOT, frame),
                floatingBox);
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_REMOVE_UPDATE,
                panel.dock().paletteManager(),
                workspace,
                sourceBox,
                paletteArray);
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_VERIFY_CLEANUP,
                panel.dock().paletteManager());
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_FIRE_STATE, panel.dock().paletteManager(), panel.palette());
        resolver.invoke(
                UiEmbeddedPanelAliases.WINDOW_SET_VISIBLE,
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_FRAME_WINDOW, frame),
                true);
        floatingPanels.put(panel.palette(), new FloatingPanel(panel, siblingAnchor, sourceBox, frame, floatingBox));
        lastFloatMillis.put(panel.palette(), System.currentTimeMillis());
        floatingFrameLifecycle.remember(frame, panel.palette(), siblingAnchor, sourceBox);
    }

    private void dockFloatingPanel(final FloatingPanel floating) {
        if (floating == null) {
            return;
        }
        // Consume the lifecycle entries before the frame is disposed: the verified
        // dispose transformer fires afterDispose for this same frame, and the entries
        // must already be gone so the callback does not dock the palette a second time.
        floatingFrameLifecycle.beginClose(floating.frame());
        final NativePanel panel = floating.panel();
        final Object workspace = currentWorkspace(panel.dock());
        final Object targetBox = resolveDockTargetBox(workspace, floating.siblingAnchor(), floating.originalBox());
        if (targetBox == null) {
            throw new IllegalStateException("Cubism dock target is unavailable");
        }
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_REMOVE_TAB, floating.floatingBox(), panel.palette());
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_ADD_TAB, targetBox, panel.palette());
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, targetBox, panel.paletteId());
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_REMOVE_UPDATE,
                panel.dock().paletteManager(),
                workspace,
                floating.floatingBox(),
                paletteArray(panel.palette()));
    }

    /**
     * Prefers the palette's original dock box (where it lived before floating),
     * falling back to the sibling anchor box, then the first palette box.
     */
    private Object resolveDockTargetBox(final Object workspace, final Object siblingAnchor, final Object originalBox) {
        if (originalBox != null && isDockBoxInWorkspaceTree(workspace, originalBox)) {
            return originalBox;
        }
        if (siblingAnchor != null) {
            final Object siblingBox =
                    resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, workspace, siblingAnchor);
            if (siblingBox != null) {
                return siblingBox;
            }
        }
        return resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_FIRST_PALETTE_BOX, workspace);
    }

    /** Returns whether the exact box identity is still attached to the current workspace tree. */
    boolean isDockBoxInWorkspaceTree(final Object workspace, final Object box) {
        if (workspace == null || box == null) {
            return false;
        }
        try {
            final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
            if (rootContainer == null) {
                return false;
            }
            return traversal.containsComponent(
                    resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer), box);
        } catch (RuntimeException failure) {
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "floating-panels", "Original dock box tree validation failed safely", failure);
            return false;
        }
    }

    private void dockEntry(
            final Object workspace,
            final Object sourceBox,
            final NativePanel panel,
            final Object siblingAnchor,
            final Object originalBox) {
        final Object targetBox = resolveDockTargetBox(workspace, siblingAnchor, originalBox);
        if (targetBox == null) {
            throw new IllegalStateException("Cubism dock target is unavailable");
        }
        // Idempotent docking: skip when the palette is already in the target box,
        // which can happen when the tab close and the frame dispose both fire.
        if (paletteBoxContains(targetBox, panel.palette())) {
            dev.turboism.runtime.log.RuntimeDiagnostics.debug(
                    "floating-panels", "Dock entry skipped because the panel is already docked");
            return;
        }
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_REMOVE_TAB, sourceBox, panel.palette());
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_ADD_TAB, targetBox, panel.palette());
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, targetBox, panel.paletteId());
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_REMOVE_UPDATE,
                panel.dock().paletteManager(),
                workspace,
                sourceBox,
                paletteArray(panel.palette()));
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_VERIFY_CLEANUP,
                panel.dock().paletteManager());
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_FIRE_STATE, panel.dock().paletteManager(), panel.palette());
        // Restore palette visibility in the dock wrapper, matching the legacy merge path.
        resolver.invoke(
                UiEmbeddedPanelAliases.DOCK_SET_PALETTE_VISIBLE, panel.dock().dockManager(), panel.palette(), true);
    }

    private Object currentWorkspace(final NativeDock dock) {
        final Object workspace =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE, dock.paletteManager());
        if (workspace == null) {
            throw new IllegalStateException("Cubism current workspace is unavailable");
        }
        return workspace;
    }

    private Object paletteArray(final Object palette) {
        final Object array = java.lang.reflect.Array.newInstance(palette.getClass(), 1);
        java.lang.reflect.Array.set(array, 0, palette);
        return array;
    }

    private boolean paletteBoxContains(final Object box, final Object palette) {
        if (box == null || palette == null) {
            return false;
        }
        final Object rawPalettes = resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_PALETTES, box);
        if (!(rawPalettes instanceof List<?> palettes)) {
            return false;
        }
        for (Object candidate : palettes) {
            if (candidate == palette) {
                return true;
            }
        }
        return false;
    }

    /**
     * Handles the exact palette-frame disposal callback after the host has detached the frame.
     *
     * @param frame the frame
     */
    public void onFloatingFrameDisposed(final Object frame) {
        if (frame == null) {
            return;
        }
        final long disposedGeneration = hostGeneration;
        // The host resets (dispose + rebuild) the floating frame while creating a
        // new floating window for the same palette. Within a short window after
        // floatPanel this dispose is that reset, not a user close; merging the
        // panel back into the dock then would drop the floating window right
        // after it appeared. Only merge when the dispose happens outside the
        // window (a real user close). The suppression is scoped to the palettes
        // carried by this frame: an unrelated palette's recent float must not
        // swallow a genuine user close.
        final List<FloatingFrameLifecycle.Entry> entries = floatingFrameLifecycle.beginClose(frame);
        if (entries.isEmpty() || !hostActive) {
            return;
        }
        if (recentFloatSuppressesMerge(lastFloatMillis, entries, System.currentTimeMillis())) {
            return;
        }
        // The dispose transformer fires before the host method returns. Defer the
        // merge with two EDT hops (matching the approved legacy sequence) so the
        // host's own post-dispose cleanup cannot overwrite our docking result.
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> {
            if (!hostActive || hostGeneration != disposedGeneration) {
                return;
            }
            try {
                mergeDisposedFrameEntries(frame, entries);
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "floating-panels", "Floating-frame merge failed safely", failure);
            }
        }));
    }

    private void mergeDisposedFrameEntries(
            final Object disposedFrame, final List<FloatingFrameLifecycle.Entry> entries) {
        final FloatingPanel template = entries.stream()
                .map(entry -> floatingPanels.get(entry.palette()))
                .filter(Objects::nonNull)
                .filter(floating -> floating.frame() == disposedFrame)
                .findFirst()
                .orElse(null);
        if (template == null) {
            return;
        }
        final Object workspace = currentWorkspace(template.panel().dock());
        for (FloatingFrameLifecycle.Entry entry : entries) {
            // Any palette can be floating; the FloatingPanel carries the NativePanel.
            final FloatingPanel floating = floatingPanels.get(entry.palette());
            if (floating == null || floating.frame() != disposedFrame) {
                continue;
            }
            // The palette lives in the floating palette box, not in any workspace box.
            final Object sourceBox = floating.floatingBox();
            if (sourceBox != null) {
                dockEntry(workspace, sourceBox, floating.panel(), entry.siblingAnchor(), entry.originalBox());
            }
            floatingPanels.remove(entry.palette());
            lastFloatMillis.remove(entry.palette());
        }
        refresh(template.panel().dock());
    }

    /**
     * Handles the floating-tab close button callback. When the palette is floating,
     * it is docked back and the native close is cancelled; otherwise the native close
     * proceeds unchanged.
     *
     * @param palette the native palette whose floating tab was closed by the user
     * @return {@code true} when the native close was cancelled and the palette docked
     */
    public boolean onFloatingTabCloseRequested(final Object palette) {
        if (palette == null) {
            return false;
        }
        return onEdt(() -> {
            if (!hostActive) {
                return false;
            }
            final FloatingPanel floating = floatingPanels.get(palette);
            if (floating == null) {
                return false;
            }
            final NativePanel panel = nativePanel(palette);
            final Object workspace = currentWorkspace(panel.dock());
            dev.turboism.runtime.log.RuntimeDiagnostics.debug("floating-panels", "Docking one closed floating panel");
            dockEntry(workspace, floating.floatingBox(), panel, floating.siblingAnchor(), floating.originalBox());
            floatingPanels.remove(palette);
            lastFloatMillis.remove(palette);
            floatingFrameLifecycle.forget(palette);
            refresh(panel.dock());
            return true;
        });
    }

    /**
     * Suppression window check scoped to the disposed frame's own palettes: a palette that
     * was floated moments ago suppresses the merge for its own frame's reset dispose — an
     * unrelated palette's recent float must not swallow this frame's genuine user close.
     */
    static boolean recentFloatSuppressesMerge(
            final Map<Object, Long> floatMillis,
            final List<FloatingFrameLifecycle.Entry> entries,
            final long nowMillis) {
        synchronized (floatMillis) {
            return entries.stream()
                    .map(entry -> floatMillis.get(entry.palette()))
                    .filter(Objects::nonNull)
                    .anyMatch(at -> nowMillis - at < FLOAT_RESET_SUPPRESS_MILLIS);
        }
    }

    Long lastFloatMillisForTest(final Object palette) {
        return lastFloatMillis.get(palette);
    }

    void noteFloatForTest(final Object palette, final long atMillis) {
        lastFloatMillis.put(palette, atMillis);
    }

    private void requireActiveHost(final long expectedGeneration) {
        if (!hostActive || hostGeneration != expectedGeneration) {
            throw new IllegalStateException("embedded-panel host binding is no longer active");
        }
    }

    /**
     * Returns the workspace palette box holding the fewest docked tabs, or null when
     * the workspace has no palette box at all. Empty boxes are preferred first and
     * ties resolve toward the first box in traversal order, so a custom tab reuses
     * the least-loaded dock column and leftover empty docks get filled.
     */
    private Object findSparsestPaletteBox(final Object workspace) {
        final Object rootContainer = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ROOT_CONTAINER, workspace);
        if (rootContainer == null) {
            return null;
        }
        final Object rootComponent = resolver.invoke(UiEmbeddedPanelAliases.ROOT_COMPONENT, rootContainer);
        if (rootComponent == null) {
            return null;
        }
        return sparsestBoxInTree(rootComponent);
    }

    /** Depth-first traversal over the workspace split tree; palette boxes are leaves. */
    private Object sparsestBoxInTree(final Object component) {
        if (component == null || traversal.isPaletteBox(component)) {
            return component;
        }
        if (!traversal.isSplitContainer(component)) {
            // Non-split components (e.g. CPMContentsBox) are never palette-box
            // containers and cannot be expanded.
            return null;
        }
        Object sparsest = null;
        int sparsestTabs = Integer.MAX_VALUE;
        for (Object child : traversal.splitContents(component)) {
            final Object candidate = sparsestBoxInTree(child);
            if (candidate == null) {
                continue;
            }
            final int tabs = traversal.paletteTabCount(candidate);
            if (tabs < sparsestTabs) {
                sparsest = candidate;
                sparsestTabs = tabs;
            }
        }
        return sparsest;
    }

    /**
     * Shows the palette by docking it into the workspace palette box with the fewest
     * docked tabs (see {@link #findSparsestPaletteBox}), so a custom tab reuses the
     * least-loaded dock column instead of opening a new one. Only a workspace without
     * any palette box at all runs the native new-column path (workspace activate
     * query + setPaletteVisible(true)).
     */
    private void showPaletteInWorkspace(final NativeDock dock, final Object palette, final Object paletteId) {
        final Object workspace =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE, dock.paletteManager());
        if (workspace == null) {
            throw new IllegalStateException("Cubism current workspace is unavailable");
        }
        final Object targetBox = findSparsestPaletteBox(workspace);
        if (targetBox != null) {
            // The palette is now attached to the workspace tree; the following native
            // updateWindowMenuItem visibility derivation checks the menu item.
            resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_ADD_TAB, targetBox, palette);
            resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_SET_SELECTED, targetBox, paletteId);
            return;
        }
        resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_ACTIVATE, workspace, palette);
        resolver.invoke(UiEmbeddedPanelAliases.DOCK_SET_PALETTE_VISIBLE, dock.dockManager(), palette, true);
    }

    private void requestActivation(
            final NativeDock dock, final Object palette, final Object paletteId, final AtomicBoolean closed) {
        runOnEdtLater(() -> {
            if (closed.get()) {
                return;
            }
            showPaletteInWorkspace(dock, palette, paletteId);
            refresh(dock);
        });
    }

    private void removePaletteFromWorkspace(final NativeDock dock, final Object palette) {
        final Object workspace =
                resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_CURRENT_WORKSPACE, dock.paletteManager());
        if (workspace == null) {
            throw new IllegalStateException("Cubism current workspace is unavailable during cleanup");
        }
        final Object paletteBox = resolver.invoke(UiEmbeddedPanelAliases.WORKSPACE_PALETTE_BOX_FOR, workspace, palette);
        if (paletteBox == null) {
            return;
        }
        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_BOX_REMOVE_TAB, paletteBox, palette);
        final Object paletteArray = java.lang.reflect.Array.newInstance(palette.getClass(), 1);
        java.lang.reflect.Array.set(paletteArray, 0, palette);
        resolver.invoke(
                UiEmbeddedPanelAliases.PALETTE_MANAGER_REMOVE_UPDATE,
                dock.paletteManager(),
                workspace,
                paletteBox,
                paletteArray);

        resolver.invoke(UiEmbeddedPanelAliases.PALETTE_MANAGER_VERIFY_CLEANUP, dock.paletteManager());
    }

    private WindowMenuItem installWindowMenuItem(
            final NativeDock dock,
            final String label,
            final String nativeItemId,
            final Object paletteId,
            final Object palette,
            final Runnable activate) {
        final Object window = resolver.invoke(UiEmbeddedPanelAliases.MAIN_FRAME_WINDOW, dock.mainFrame());
        final Object menuBar = resolver.invoke(UiEmbeddedPanelAliases.WINDOW_MENU_BAR, window);
        if (menuBar == null) {
            throw new IllegalStateException("Cubism menu bar is unavailable");
        }
        final Object rawMenus = resolver.invoke(UiEmbeddedPanelAliases.MENU_BAR_MENUS, menuBar);
        if (!(rawMenus instanceof List<?> menus)) {
            throw new IllegalStateException("Cubism top-menu collection is unavailable");
        }
        final Object windowMenu = menus.stream()
                .filter(menu -> {
                    final Object peer = resolver.invoke(UiEmbeddedPanelAliases.MENU_SWING, menu);
                    return peer instanceof JMenu swingMenu && WINDOW_MENU_LABELS.contains(swingMenu.getText());
                })
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Cubism Window menu is unavailable"));
        final Object menuPeer = resolver.invoke(UiEmbeddedPanelAliases.MENU_SWING, windowMenu);
        if (menuPeer instanceof JMenu menu && menu.getRootPane() != null) {
            paletteDragGuard.attach(
                    menu.getRootPane().getLayeredPane(), dock.paletteManager().getClass());
        }
        final Object rawItems = resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEMS, windowMenu);
        if (!(rawItems instanceof List<?> items)) {
            throw new IllegalStateException("Cubism Window-menu items are unavailable");
        }
        // Idempotent materialization: a previous panel teardown may have failed
        // before detaching the menu item (e.g. the palette was already closed).
        // Detach any stale item with the same id instead of failing, so a rebuild
        // after a host-side panel close can always re-install cleanly.
        final List<?> staleItems = items.stream()
                .filter(item -> nativeItemId.equals(resolver.invoke(UiEmbeddedPanelAliases.WIDGET_NAME, item)))
                .toList();
        if (!staleItems.isEmpty()) {
            for (Object stale : staleItems) {
                items.remove(stale);
                final Object stalePeer = resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEM_SWING, stale);
                if (stalePeer instanceof JMenuItem staleItem) {
                    if (menuPeer instanceof JMenu menu) {
                        menu.remove(staleItem);
                    }
                }
            }
            refreshMenu(menuBar);
        }

        // CCheckMenuItem (Swing peer JCheckBoxMenuItem) carries the selected state that the
        // native updateWindowMenuItem derives from palette visibility; a plain CMenuItem has no
        // check mark. The functional callback is a constructor argument, so it must exist before
        // the item; the item is only observable at click time, hence the holder.
        final Object[] nativeItemRef = new Object[1];
        final Object callback = resolver.createFunctionalConstructorArgumentProxy(
                UiEmbeddedPanelAliases.MENU_ITEM_CHECK_CREATE, 1, ignored -> {
                    // Native toggle semantics (com.live2d.cubism.view.aa): the Swing peer already
                    // flipped its selected state on click, so isSelected is the target visibility —
                    // checked shows the palette, unchecked hides it. The hide path runs the native
                    // full route (removeTab/removePaletteUpdate and the trailing updateWindowMenuItem)
                    // through setPaletteVisible(false); the show path keeps the verified activation.
                    final boolean visible =
                            (Boolean) resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEM_IS_SELECTED, nativeItemRef[0]);
                    if (visible) {
                        activate.run();
                    } else {
                        resolver.invoke(
                                UiEmbeddedPanelAliases.DOCK_SET_PALETTE_VISIBLE, dock.dockManager(), palette, false);
                    }
                    return kotlinUnit();
                });
        final Object nativeItem = resolver.construct(UiEmbeddedPanelAliases.MENU_ITEM_CHECK_CREATE, label, callback);
        nativeItemRef[0] = nativeItem;
        resolver.invoke(UiEmbeddedPanelAliases.WIDGET_SET_NAME, nativeItem, nativeItemId);
        resolver.invoke(UiEmbeddedPanelAliases.MENU_ADD, windowMenu, nativeItem);
        // Register the palette in CEMainFrameCtrl.paletteMenuMap so the native
        // updateWindowMenuItem can maintain the check state (and does not raise
        // "Illegal state :_" in DEVELOPER_MODE builds).
        final Object mainFrameCtrl = resolver.invoke(UiEmbeddedPanelAliases.DOCK_MAIN_FRAME_CTRL, dock.dockManager());
        final Object paletteMenuMap =
                resolver.invoke(UiEmbeddedPanelAliases.MAIN_FRAME_PALETTE_MENU_MAP, mainFrameCtrl);
        putPaletteMenuEntry(paletteMenuMap, paletteId, nativeItem);
        refreshMenu(menuBar);
        return new WindowMenuItem(menuBar, windowMenu, nativeItem, paletteMenuMap, paletteId);
    }

    /** Registers one palette check item in the host paletteMenuMap (JDK HashMap). */
    private static void putPaletteMenuEntry(final Object paletteMenuMap, final Object paletteId, final Object item) {
        try {
            final java.lang.reflect.Method put =
                    HostHandleBinder.publicMethod(java.util.HashMap.class, "put", Object.class, Object.class);
            HostHandleBinder.invokeMethod(put, paletteMenuMap, paletteId, item);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cubism palette Window-menu map is not writable", failure);
        }
    }

    /** Removes the palette check item from the host paletteMenuMap (JDK HashMap). */
    private static void removePaletteMenuEntry(final Object paletteMenuMap, final Object paletteId) {
        try {
            final java.lang.reflect.Method remove =
                    HostHandleBinder.publicMethod(java.util.HashMap.class, "remove", Object.class);
            HostHandleBinder.invokeMethod(remove, paletteMenuMap, paletteId);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cubism palette Window-menu map is not writable during cleanup", failure);
        }
    }

    // Verified host paletteMenuMap and menu list use erased host types.
    @SuppressWarnings("unchecked")
    private void removeWindowMenuItem(final WindowMenuItem installed) {
        if (installed == null) {
            return;
        }
        // Drop the paletteMenuMap entry before detaching the menu item so the host can
        // never observe a map entry without a menu item.
        removePaletteMenuEntry(installed.paletteMenuMap(), installed.paletteId());
        final Object rawItems = resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEMS, installed.menu());
        if (!(rawItems instanceof List<?>)) {
            throw new IllegalStateException("Cubism Window-menu items are unavailable during cleanup");
        }
        final List<Object> items = (List<Object>) rawItems;
        if (!items.remove(installed.item())) {
            throw new IllegalStateException("embedded-panel Window-menu item is no longer host-owned");
        }
        final Object menuPeer = resolver.invoke(UiEmbeddedPanelAliases.MENU_SWING, installed.menu());
        final Object itemPeer = resolver.invoke(UiEmbeddedPanelAliases.MENU_ITEM_SWING, installed.item());
        if (!(menuPeer instanceof JMenu menu) || !(itemPeer instanceof JMenuItem item)) {
            throw new IllegalStateException("Cubism Window-menu Swing peers are unavailable");
        }
        if (menu.getPopupMenu().getComponentIndex(item) < 0) {
            throw new IllegalStateException("embedded-panel Window-menu item is no longer attached");
        }
        menu.remove(item);
        refreshMenu(installed.menuBar());
    }

    private void refreshMenu(final Object menuBar) {
        resolver.invoke(UiEmbeddedPanelAliases.WIDGET_REVALIDATE, menuBar);
        resolver.invoke(UiEmbeddedPanelAliases.WIDGET_REPAINT, menuBar);
    }

    private Object kotlinUnit() {
        return HostKotlinInterop.kotlinUnit(resolver.hostClassLoader(), "Window-menu callback");
    }

    private NativeDock resolveDock() {
        final Object app = resolver.invokeStatic(UiEmbeddedPanelAliases.APP_CONTROLLER_INSTANCE);
        final Object mainFrame = resolver.invoke(UiEmbeddedPanelAliases.APP_CONTROLLER_MAIN_FRAME, app);
        if (mainFrame == null) {
            throw new IllegalStateException("Cubism main frame is not ready");
        }
        final Object dockManager = resolver.invoke(UiEmbeddedPanelAliases.MAIN_FRAME_DOCK_MANAGER, mainFrame);
        if (dockManager == null) {
            throw new IllegalStateException("Cubism dock manager is not ready");
        }
        final Object paletteManager = resolver.invoke(UiEmbeddedPanelAliases.DOCK_PALETTE_MANAGER, dockManager);
        if (paletteManager == null) {
            throw new IllegalStateException("Cubism palette manager is not ready");
        }
        return new NativeDock(app, mainFrame, dockManager, paletteManager);
    }

    private void refresh(final NativeDock dock) {
        resolver.invoke(UiEmbeddedPanelAliases.DOCK_UPDATE_WINDOW_MENU, dock.dockManager());
        resolver.invoke(UiEmbeddedPanelAliases.APP_CONTROLLER_REPAINT, dock.app());
    }

    static void runOnEdtLater(final Runnable operation) {
        Objects.requireNonNull(operation, "operation");
        EdtDispatch.post("embedded-panel EDT post", operation);
    }

    /**
     * Renders the action callback. An injected section (B) button actionId that hits
     * {@code actionOwners} routes to the contributing pluginId; a miss, which is the panel's own A
     * button, falls back to {@code defaultPluginId}, the panel owner.
     */
    static BiConsumer<String, Optional<UiActionEvent>> routedAction(
            final EditorUiActionRouter router, final Map<String, String> actionOwners, final String defaultPluginId) {
        Objects.requireNonNull(router, "router");
        Objects.requireNonNull(actionOwners, "actionOwners");
        Objects.requireNonNull(defaultPluginId, "defaultPluginId");
        return (actionId, event) ->
                router.invoke(actionOwners.getOrDefault(actionId, defaultPluginId), actionId, event);
    }

    static void closePanel(final Runnable... operations) {
        Objects.requireNonNull(operations, "operations");
        Throwable accumulated = null;
        for (Runnable operation : operations) {
            try {
                Objects.requireNonNull(operation, "operation").run();
            } catch (Throwable failure) {
                // @containment-exempt: all close operations attempted before rethrow with fatal prioritized
                accumulated = FatalErrors.mergeForCleanup(accumulated, failure);
            }
        }
        if (accumulated != null) {
            throw FatalErrors.propagate(accumulated);
        }
    }

    private static <T> T onEdt(final Operation<T> operation) {
        return EdtDispatch.call("embedded-panel EDT operation", operation::run);
    }

    /**
     * Idempotent removal work: on acceptance timeout the task stays queued and still runs
     * exactly once when the EDT drains, so a closed panel is never orphaned.
     */
    private static void onEdtEventually(final Runnable operation) {
        EdtDispatch.runEventually("embedded-panel EDT removal", operation);
    }

    private record NativePanel(NativeDock dock, Object palette, Object paletteId) {
        private NativePanel {
            Objects.requireNonNull(dock, "dock");
            Objects.requireNonNull(palette, "palette");
            Objects.requireNonNull(paletteId, "paletteId");
        }
    }

    private record FloatingPanel(
            NativePanel panel, Object siblingAnchor, Object originalBox, Object frame, Object floatingBox) {
        private FloatingPanel {
            Objects.requireNonNull(panel, "panel");
            Objects.requireNonNull(frame, "frame");
            Objects.requireNonNull(floatingBox, "floatingBox");
        }
    }

    private record WindowMenuItem(Object menuBar, Object menu, Object item, Object paletteMenuMap, Object paletteId) {
        private WindowMenuItem {
            Objects.requireNonNull(menuBar, "menuBar");
            Objects.requireNonNull(menu, "menu");
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(paletteMenuMap, "paletteMenuMap");
            Objects.requireNonNull(paletteId, "paletteId");
        }
    }

    private record NativeDock(Object app, Object mainFrame, Object dockManager, Object paletteManager) {
        private NativeDock {
            Objects.requireNonNull(app, "app");
            Objects.requireNonNull(mainFrame, "mainFrame");
            Objects.requireNonNull(dockManager, "dockManager");
            Objects.requireNonNull(paletteManager, "paletteManager");
        }
    }

    @FunctionalInterface
    private interface Operation<T> {
        T run();
    }
}

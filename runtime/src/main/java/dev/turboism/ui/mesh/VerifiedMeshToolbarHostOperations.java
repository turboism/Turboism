package dev.turboism.ui.mesh;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.contribution.MeshToolToolbarCoordinator;
import dev.turboism.ui.contribution.MeshToolbarContributionDescriptor;
import dev.turboism.ui.contribution.MeshToolbarSliderContributionDescriptor;
import dev.turboism.ui.host.EdtDispatch;
import dev.turboism.ui.panel.ThemedHostSurface;
import dev.turboism.ui.toolbar.EditorUiPluginResourceRegistry;
import dev.turboism.ui.toolbar.ToolbarIconLoader;
import java.awt.event.ActionListener;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** Exact-version mesh-toolbar operations restricted to verified aliases. */
public final class VerifiedMeshToolbarHostOperations implements MeshToolbarHostOperations {

    private static final EditorCallSiteScope<GeneratedMeshToolbarCallSites> CALL_SITES = new EditorCallSiteScope<>(
            GeneratedMeshToolbarCallSites::bind,
            GeneratedMeshToolbarCallSites::isClosed,
            GeneratedMeshToolbarCallSites::close);

    private static final String MESH_TOOL_MODE_INSTANCE = "cubism.ui-main-toolbar.mesh-tool-mode.instance";
    private static final String MESH_TOOL_MODE_TOOL_PANEL = "cubism.ui-main-toolbar.mesh-tool-mode.tool-panel";
    private static final String MESH_TOOL_PANEL_ARROW_BUTTON = "cubism.ui-main-toolbar.mesh-tool-panel.arrow-button";
    private static final String ABSTRACT_BUTTON_SET_SELECTED = "cubism.ui-main-toolbar.abstract-button.set-selected";
    private static final String ABSTRACT_BUTTON_CLASS = "cubism.ui-main-toolbar.abstract-button.class";
    private static final String ABSTRACT_BUTTON_GET_JABSTRACT_BUTTON =
            "cubism.ui-main-toolbar.abstract-button.get-jabstract-button";
    private static final String ABSTRACT_BUTTON_SET_ICON = "cubism.ui-main-toolbar.abstract-button.set-icon";
    private static final String ABSTRACT_BUTTON_SET_PRESSED_ICON =
            "cubism.ui-main-toolbar.abstract-button.set-pressed-icon";
    private static final String ABSTRACT_BUTTON_SET_SELECTED_ICON =
            "cubism.ui-main-toolbar.abstract-button.set-selected-icon";
    private static final String ABSTRACT_BUTTON_SET_DISABLED_ICON =
            "cubism.ui-main-toolbar.abstract-button.set-disabled-icon";
    private static final String ABSTRACT_BUTTON_SET_DISABLED_SELECTED_ICON =
            "cubism.ui-main-toolbar.abstract-button.set-disabled-selected-icon";
    private static final String WIDGET_PARENT = "cubism.ui-main-toolbar.widget.parent";
    private static final String WIDGET_JCOMPONENT = "cubism.ui-main-toolbar.widget.jcomponent";
    private static final String WIDGET_NAME = "cubism.ui-main-toolbar.widget.name";
    private static final String WIDGET_SET_NAME = "cubism.ui-main-toolbar.widget.set-name";
    private static final String WIDGET_SET_TOOLTIP = "cubism.ui-main-toolbar.widget.set-tooltip";
    private static final String WIDGET_SET_PREF_WIDTH = "cubism.ui-main-toolbar.widget.set-pref-width";
    private static final String WIDGET_SET_PREF_HEIGHT = "cubism.ui-main-toolbar.widget.set-pref-height";
    private static final String WIDGET_REVALIDATE = "cubism.ui-main-toolbar.widget.revalidate";
    private static final String WIDGET_REPAINT = "cubism.ui-main-toolbar.widget.repaint";
    private static final String CONTAINER_CHILDREN = "cubism.ui-main-toolbar.container.children";
    private static final String CONTAINER_ADD = "cubism.ui-main-toolbar.container.add";
    private static final String CONTAINER_REMOVE = "cubism.ui-main-toolbar.container.remove";
    private static final String ICON_BUTTON_CREATE = "cubism.ui-main-toolbar.icon-button.create";
    private static final String ICON_BUTTON_SET_ROLLOVER_ICON = "cubism.ui-main-toolbar.icon-button.set-rollover-icon";
    private static final String ICON_CLASS = "cubism.ui-main-toolbar.icon.class";
    private static final String ICON_CREATE = "cubism.ui-main-toolbar.icon.create";
    private static final String MESH_BUTTON_PREFIX = "turboism:mesh:";
    private static final String MESH_TOOL_PANEL_PANEL = "cubism.ui-main-toolbar.mesh-tool-panel.panel";
    private static final String VBOX_CREATE = "cubism.ui-main-toolbar.vbox.create";
    private static final String MIRROR_FOLDING_PANE = hostSymbol("meshEditToolPanel.mirrorEditFoldingPaneField");
    private static final String SLIDER_ROW_SUFFIX = ":row";
    private static final int TITLE_INDEX = 0;
    private static final int SLIDER_INDEX = 1;
    private static final int SLIDER_WIDTH = 140;
    private static final int SLIDER_HEIGHT = 24;
    private static final String SLIDER_CLASS = "cubism.ui-main-toolbar.slider.class";
    private static final String SLIDER_CREATE = "cubism.ui-main-toolbar.slider.create";
    private static final String SLIDER_VALUE = "cubism.ui-main-toolbar.slider.value";
    private static final String SLIDER_SET_VALUE = "cubism.ui-main-toolbar.slider.set-value";
    private static final String SLIDER_SET_MIN = "cubism.ui-main-toolbar.slider.set-min";
    private static final String SLIDER_SET_MAX = "cubism.ui-main-toolbar.slider.set-max";
    private static final String SLIDER_SET_ON_CHANGED = "cubism.ui-main-toolbar.slider.set-on-changed";
    private static final String MESH_SLIDER_PREFIX = "turboism:mesh-slider:";

    private final VerifiedMemberResolver resolver;
    private final EditorUiPluginResourceRegistry resources;
    private final MeshToolToolbarCoordinator coordinator;
    /** Themed background of the native containers that receive the injected mesh-toolbar content. */
    private final ThemedHostSurface hostSurfaces = new ThemedHostSurface();

    /** One framework-owned native-tool observer per mesh-toolbar host session. All session
     *  fields below are owned by the EDT: every install/close path serializes through
     *  {@link #onEdt}, so plain fields suffice; only the per-handle idempotence stays atomic. */
    private boolean peersCaptured;

    private boolean observerBound;
    private int liveButtons;
    private List<NativePeer> nativePeers = List.of();
    private ActionListener nativeCallback;

    /**
     * One captured pre-existing native mesh-toolbar entry: the exact host wrapper (the verified
     * {@code CAbstractButton} child, whose selected state is mutated through the verified
     * {@code setSelected} seam) paired with its unwrapped Swing {@link AbstractButton} peer (the
     * real native event source the session observer binds to). Both identities stay paired for
     * the whole host session; a wrapper is never mutated through its inner Swing model and a
     * peer is never treated as the wrapper.
     */
    private record NativePeer(Object wrapper, AbstractButton peer) {
        private NativePeer {
            Objects.requireNonNull(wrapper, "wrapper");
            Objects.requireNonNull(peer, "peer");
        }
    }

    /**
     * Creates a new {@code VerifiedMeshToolbarHostOperations} instance.
     *
     * @param resolver the resolver
     * @param resources the resources
     * @param coordinator the coordinator
     */
    public VerifiedMeshToolbarHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiPluginResourceRegistry resources,
            final MeshToolToolbarCoordinator coordinator) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public ButtonHandle addButton(final MeshToolbarContributionDescriptor contribution, final Runnable action) {
        Objects.requireNonNull(contribution, "contribution");
        Objects.requireNonNull(action, "action");
        return onEdt(() -> installButton(contribution, action));
    }

    @Override
    public Registration onRebuild(final Runnable reconcile) {
        Objects.requireNonNull(reconcile, "reconcile");
        final Registration state = coordinator.onStateChanged(reconcile);
        final AtomicBoolean closed = new AtomicBoolean();
        final boolean[] previousDark = {ToolbarIconLoader.isDarkTheme()};
        // The look-and-feel event is the only theme-change source: a polled duplicate of the
        // same comparison only re-read the identical value four times a second.
        final PropertyChangeListener lafListener = event -> {
            if (!"lookAndFeel".equals(event.getPropertyName())) return;
            SwingUtilities.invokeLater(() -> {
                if (closed.get()) return;
                // The injected host keeps a resolved background, so it repaints on every theme
                // change even while the light/dark verdict itself stays the same.
                hostSurfaces.refresh();
                final boolean currentDark = ToolbarIconLoader.isDarkTheme();
                if (currentDark == previousDark[0]) return;
                previousDark[0] = currentDark;
                reconcile.run();
            });
        };
        UIManager.addPropertyChangeListener(lafListener);
        return () -> {
            if (!closed.compareAndSet(false, true)) return;
            UIManager.removePropertyChangeListener(lafListener);
            state.close();
        };
    }

    @Override
    public SliderHandle addSlider(
            final MeshToolbarSliderContributionDescriptor contribution,
            final java.util.function.IntConsumer onChanged) {
        Objects.requireNonNull(contribution, "contribution");
        Objects.requireNonNull(onChanged, "onChanged");
        return onEdt(() -> installSlider(contribution, onChanged));
    }

    private SliderHandle installSlider(
            final MeshToolbarSliderContributionDescriptor contribution,
            final java.util.function.IntConsumer onChanged) {
        final Object toolPanel = resolveToolPanel();
        final Object panel = panelContainer(toolPanel);
        final List<?> children = children(panel);
        final Object mirrorPane = HostHandleBinder.readField(toolPanel, MIRROR_FOLDING_PANE);
        final int mirrorIndex = identityIndexOf(children, mirrorPane);
        if (mirrorIndex < 0) throw new IllegalStateException("mesh-toolbar mirror section is unavailable");
        final String nativeId = MESH_SLIDER_PREFIX
                + contribution.pluginId()
                + ":"
                + contribution.pluginGeneration()
                + ":"
                + contribution.controlId();
        final String rowId = nativeId + SLIDER_ROW_SUFFIX;
        if (children.stream()
                .anyMatch(widget ->
                        rowId.equals(CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetName, widget)))) {
            throw new IllegalStateException("mesh-toolbar slider contribution is already materialized");
        }

        final Object slider = CALL_SITES.instantiate(
                resolver,
                GeneratedMeshToolbarCallSites::sliderCreate,
                0,
                contribution.minimum(),
                contribution.maximum(),
                contribution.currentValue());
        if (!CALL_SITES.matchesType(resolver, GeneratedMeshToolbarCallSites::sliderClass, slider)) {
            throw new IllegalStateException("mesh-toolbar slider has an unverified type");
        }
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::sliderSetMin, slider, contribution.minimum());
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::sliderSetMax, slider, contribution.maximum());
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::sliderSetValue, slider, contribution.currentValue());
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetSetName, slider, nativeId);
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetSetTooltip, slider, contribution.label());
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetSetPrefWidth, slider, SLIDER_WIDTH);
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetSetPrefHeight, slider, SLIDER_HEIGHT);
        final Object callback = resolver.createFunctionalArgumentProxy(SLIDER_SET_ON_CHANGED, 0, ignored -> {
            onChanged.accept(valueOf(slider));
            return kotlinUnit();
        });
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::sliderSetOnChanged, slider, callback);

        final Object row = CALL_SITES.instantiate(resolver, GeneratedMeshToolbarCallSites::vboxCreate);
        final Object title =
                CALL_SITES.instantiate(resolver, GeneratedMeshToolbarCallSites::labelCreate, contribution.label());
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetSetName, row, rowId);
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::containerAdd, row, title, TITLE_INDEX);
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::containerAdd, row, slider, SLIDER_INDEX);
        final JComponent rowPeer = Objects.requireNonNull(peer(row), "mesh-toolbar slider row peer");
        rowPeer.setVisible(false);
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::containerAdd, panel, row, mirrorIndex);
        final JComponent themedRoot = themeControls(panel);
        refresh(panel);

        final AtomicBoolean closed = new AtomicBoolean();
        return new SliderHandle() {
            @Override
            public void setVisible(final boolean visible) {
                onEdt(() -> {
                    if (!closed.get() && rowPeer.isVisible() != visible) {
                        rowPeer.setVisible(visible);
                        refresh(panel);
                    }
                    return null;
                });
            }

            @Override
            public int value() {
                return onEdt(() -> valueOf(slider));
            }

            @Override
            public void setValue(final int value) {
                onEdt(() -> {
                    CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::sliderSetValue, slider, value);
                    return null;
                });
            }

            @Override
            public void close() {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                onEdtEventually(() -> {
                    CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::containerRemove, panel, row);
                    releaseControls(themedRoot);
                    refresh(panel);
                });
            }
        };
    }

    private int valueOf(final Object slider) {
        final Object value = CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::sliderValue, slider);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("mesh-toolbar slider value is unavailable");
        }
        return number.intValue();
    }

    private Object resolveToolPanel() {
        final Object instance =
                CALL_SITES.getStaticField(resolver, GeneratedMeshToolbarCallSites::meshToolModeInstance);
        if (instance == null) {
            throw new IllegalStateException("mesh-toolbar tool mode is unavailable");
        }
        final Object panel = CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::meshToolModeToolPanel, instance);
        if (panel == null) {
            throw new IllegalStateException("mesh-toolbar tool panel is unavailable");
        }
        return panel;
    }

    private Object panelContainer(final Object panel) {
        final Object container = CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::meshToolPanelPanel, panel);
        if (container == null) {
            throw new IllegalStateException("mesh-toolbar slider anchor container is unavailable");
        }
        return container;
    }

    private ButtonHandle installButton(final MeshToolbarContributionDescriptor contribution, final Runnable action) {
        final Object arrow = resolveArrow();
        final Object container = CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetParent, arrow);
        if (container == null) {
            throw new IllegalStateException("mesh-toolbar anchor parent is unavailable");
        }
        final List<?> children = children(container);
        final int arrowIndex = identityIndexOf(children, arrow);
        if (arrowIndex < 0) {
            throw new IllegalStateException("mesh-toolbar anchor is not a child of its parent");
        }

        final String nativeId = MESH_BUTTON_PREFIX
                + contribution.pluginId()
                + ":"
                + contribution.pluginGeneration()
                + ":"
                + contribution.toolId();
        if (children.stream()
                .anyMatch(widget -> nativeId.equals(
                        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetName, widget)))) {
            throw new IllegalStateException("mesh-toolbar contribution is already materialized");
        }

        final Icon normal =
                icon(contribution.pluginId(), contribution.pluginGeneration(), contribution.iconResourcePath());
        final Icon active =
                icon(contribution.pluginId(), contribution.pluginGeneration(), contribution.activeIconResourcePath());
        final Icon rollOver =
                icon(contribution.pluginId(), contribution.pluginGeneration(), contribution.rollOverIconResourcePath());
        final Icon selected =
                icon(contribution.pluginId(), contribution.pluginGeneration(), contribution.selectedIconResourcePath());
        final Icon disabled =
                icon(contribution.pluginId(), contribution.pluginGeneration(), contribution.disabledIconResourcePath());
        final Icon disabledSelected = icon(
                contribution.pluginId(),
                contribution.pluginGeneration(),
                contribution.disabledSelectedIconResourcePath());
        final Object callback = resolver.createFunctionalConstructorArgumentProxy(ICON_BUTTON_CREATE, 1, ignored -> {
            action.run();
            return kotlinUnit();
        });
        final Object button =
                CALL_SITES.instantiate(resolver, GeneratedMeshToolbarCallSites::iconButtonCreate, normal, callback);

        // The host button is a CAbstractButton-derived wrapper, never a Swing component. The
        // six exact state icons are installed through the verified CAbstractButton CIcon state
        // setters: one distinct host CIcon value per owned 32x32 resource, constructed through
        // the verified CIcon(javax.swing.Icon) alias. Direct Swing icon slots are not the native
        // state contract, and any type/conversion/setter failure fails closed before any host
        // state change or container insertion.
        if (!CALL_SITES.matchesType(resolver, GeneratedMeshToolbarCallSites::abstractButtonClass, button)) {
            throw new IllegalStateException("mesh-toolbar button has an unverified host type");
        }
        final Object unwrapped =
                CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::abstractButtonGetJabstractButton, button);
        if (!(unwrapped instanceof AbstractButton swingButton)) {
            throw new IllegalStateException("mesh-toolbar button does not expose a Swing AbstractButton");
        }
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::abstractButtonSetIcon, button, hostIcon(normal));
        CALL_SITES.call(
                resolver, GeneratedMeshToolbarCallSites::abstractButtonSetPressedIcon, button, hostIcon(active));
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::iconButtonSetRolloverIcon, button, hostIcon(rollOver));
        CALL_SITES.call(
                resolver, GeneratedMeshToolbarCallSites::abstractButtonSetSelectedIcon, button, hostIcon(selected));
        CALL_SITES.call(
                resolver, GeneratedMeshToolbarCallSites::abstractButtonSetDisabledIcon, button, hostIcon(disabled));
        CALL_SITES.call(
                resolver,
                GeneratedMeshToolbarCallSites::abstractButtonSetDisabledSelectedIcon,
                button,
                hostIcon(disabledSelected));
        swingButton.setRolloverEnabled(true);
        // FlatLaf needs the native content area to paint the selection highlight.
        swingButton.setOpaque(false);
        swingButton.setBorderPainted(false);
        swingButton.setFocusPainted(false);
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetSetName, button, nativeId);
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetSetTooltip, button, contribution.label());
        // No forced footprint: the host icon button adopts the native mesh-toolbar row sizing
        // exactly like its adjacent native peers; the six owned 32x32 rasters stay the baseline.

        // Native peer-tool mutual exclusion: every native unwrapped Swing AbstractButton peer
        // already present in the verified container (including the first arrow peer) is captured
        // BEFORE any Turboism contribution is inserted, and one framework-owned observer object
        // with a single common callback is bound once per mesh-toolbar host session. The real
        // host activates its native wrapper through the inner Swing button's ActionEvent, so
        // mouse, keyboard and programmatic native activation share one route: at native
        // activation the observer captures the exact custom-tool identity active at that moment
        // and queues exactly one exact-identity deactivation after the current EDT action turn;
        // a stale signal can never cancel a later custom tool, and the coordinator state-change
        // chain then reconciles the exact selection state of every contribution button in place.
        // The preflight also validates every existing native wrapper before the contribution is
        // inserted, so a broken peer fails closed before any visible contribution or listener
        // side effect.
        captureNativePeers(container, arrow);

        CALL_SITES.call(
                resolver,
                GeneratedMeshToolbarCallSites::containerAdd,
                container,
                button,
                meshInsertionIndex(children, arrowIndex));
        final JComponent themedRoot = themeControls(container);
        refresh(container);

        try {
            if (liveButtons == 0) {
                // First contribution of this host session: bind the session observer
                // transactionally, publishing bound/count state only after every listener is
                // installed, so a partial binding failure is rolled back and stays retryable.
                bindSessionObserver();
                liveButtons = 1;
            } else {
                liveButtons++;
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: cleanups run and merge before rethrow with fatal prioritized
            Throwable toThrow = failure;
            // Roll back the just-inserted contribution: the binding failed, so no handle must
            // be returned and the container must not keep a button with no working observer.
            try {
                CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::containerRemove, container, button);
                releaseControls(themedRoot);
                refresh(container);
            } catch (RuntimeException | Error cleanupFailure) {
                // @containment-exempt: cleanup failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
            }
            throw FatalErrors.propagate(toThrow);
        }

        final AtomicBoolean closed = new AtomicBoolean();
        return new ButtonHandle() {
            @Override
            public void setSelected(final boolean selected) {
                onEdt(() -> {
                    if (selected) {
                        // Native/custom visual exclusivity, framework side: before any
                        // Turboism custom handle is shown selected, every captured pre-existing
                        // native wrapper is cleared through the same verified host
                        // {@code setSelected(Z)} seam. Applying {@code selected=false} to a
                        // Turboism handle never restores a native highlight (the user chose no
                        // restoration on voluntary exit), and a newly clicked native tool
                        // keeps whatever state Cubism itself set: the session observer only
                        // deactivates the exact custom tool, it never touches native state.
                        clearNativeSelections();
                    }
                    CALL_SITES.call(
                            resolver, GeneratedMeshToolbarCallSites::abstractButtonSetSelected, button, selected);
                    return null;
                });
            }

            @Override
            public void close() {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                onEdtEventually(() -> {
                    // The session-observer bookkeeping must run even when the contribution
                    // removal fails: a throwing removal must never leak the listener binding.
                    // The primary removal/refresh failure (RuntimeException or Error) is held
                    // unchanged and rethrown with its original identity; any cleanup failure is
                    // suppressed onto that same object, exactly once.
                    Throwable primary = null;
                    try {
                        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::containerRemove, container, button);
                        releaseControls(themedRoot);
                        refresh(container);
                    } catch (RuntimeException | Error failure) {
                        // @containment-exempt: primary removal failure captured and merged below
                        primary = failure;
                    }
                    try {
                        if (liveButtons > 0) {
                            liveButtons--;
                        }
                        if (liveButtons == 0) {
                            unbindSessionObserver();
                        }
                    } catch (RuntimeException | Error cleanupFailure) {
                        // @containment-exempt: unbind failure merged with fatal prioritized before rethrow
                        primary = FatalErrors.mergeForCleanup(primary, cleanupFailure);
                    }
                    if (primary != null) {
                        throw FatalErrors.propagate(primary);
                    }
                });
            }
        };
    }

    /**
     * Preflight: classifies every native {@code CAbstractButton} wrapper already present in the
     * verified container, including the first arrow peer (the exact-host evidence proves the
     * arrow's unwrapped peer is the real native event source), and excludes every widget whose
     * name starts with the Turboism mesh-button prefix (a Turboism contribution must never be
     * mistaken for a native peer tool), unwrapping each wrapper through the verified
     * {@code getJAbstractButton} seam. A wrapper that does not expose a Swing
     * {@link AbstractButton} fails closed here, before any container insertion or listener side
     * effect.
     */
    private List<NativePeer> resolveNativePeers(final Object container, final Object arrow) {
        final ArrayList<NativePeer> peers = new ArrayList<>();
        for (Object child : children(container)) {
            if (!CALL_SITES.matchesType(resolver, GeneratedMeshToolbarCallSites::abstractButtonClass, child)) {
                continue;
            }
            // The widget-system name is read through the verified alias (the host widget name
            // is not necessarily the Swing component name), so the exclusion matches exactly
            // what {@code WIDGET_SET_NAME} wrote.
            final Object name = CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetName, child);
            if (name instanceof String value && value.startsWith(MESH_BUTTON_PREFIX)) {
                continue;
            }
            final Object unwrapped =
                    CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::abstractButtonGetJabstractButton, child);
            if (!(unwrapped instanceof AbstractButton peer)) {
                throw new IllegalStateException("mesh-toolbar native peer does not expose a Swing AbstractButton");
            }
            peers.add(new NativePeer(child, peer));
        }
        // The arrow anchor's exact unwrapped peer must be part of the captured native set
        // (exact-host evidence: it is the real native event source). If exact classification
        // ever drifts so the arrow is not captured, fail closed before any insertion or
        // listener side effect instead of silently losing the native switch signal.
        final Object unwrappedArrow =
                CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::abstractButtonGetJabstractButton, arrow);
        if (!(unwrappedArrow instanceof AbstractButton arrowPeer) || !identityContains(peers, arrowPeer)) {
            throw new IllegalStateException(
                    "mesh-toolbar native arrow peer is missing from the captured native peer set");
        }
        return List.copyOf(peers);
    }

    private static boolean identityContains(final List<NativePeer> peers, final AbstractButton peer) {
        for (NativePeer captured : peers) {
            if (captured.peer() == peer) {
                return true;
            }
        }
        return false;
    }

    /**
     * Captures the pre-existing native peer set exactly once per mesh-toolbar host session,
     * before any Turboism contribution of this session is inserted. Turboism-owned siblings are
     * excluded by construction: peers are resolved before their insertion and any widget whose
     * name carries the Turboism mesh-button prefix is skipped.
     */
    private void captureNativePeers(final Object container, final Object arrow) {
        if (peersCaptured) {
            return;
        }
        // Resolve and validate first, then publish: a broken native wrapper must fail closed
        // and leave the session retryable, never cached as an empty fail-open peer set.
        final List<NativePeer> resolved = resolveNativePeers(container, arrow);
        nativePeers = resolved;
        peersCaptured = true;
    }

    /**
     * Clears selected state on every captured pre-existing native host wrapper through the
     * verified {@code CAbstractButton.setSelected(Z)} seam, never through the inner Swing
     * model. Runs before a Turboism custom handle is shown selected; a throwing wrapper fails
     * closed before any custom selected state is applied. It never re-selects and never
     * restores: the user chose no restoration of a prior native highlight on voluntary custom
     * exit, so this is the only direction native state is ever changed by the framework.
     */
    private void clearNativeSelections() {
        for (NativePeer nativePeer : nativePeers) {
            CALL_SITES.call(
                    resolver,
                    GeneratedMeshToolbarCallSites::abstractButtonSetSelected,
                    nativePeer.wrapper(),
                    Boolean.FALSE);
        }
    }

    /**
     * Binds the single framework-owned observer callback to every captured native peer exactly
     * once per mesh-toolbar host session. Swing dispatches the most recently installed listener
     * first, so this observer revokes the current custom activation before Cubism's pre-existing
     * native listener continues. The callback never guesses, activates, selects, or restores a
     * native tool, and plugin callback failures are contained at this host ingress.
     */
    private void bindSessionObserver() {
        if (observerBound) {
            return;
        }
        final ActionListener callback = event -> {
            try {
                coordinator.nativeToolActivated();
            } catch (Throwable ignored) {
                dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(ignored);
                // Native Cubism action ingress must remain non-throwing.
            }
        };
        // Transactional: publish the bound state only after every listener is installed; a
        // partial failure removes the listeners already bound and rethrows so the caller can
        // roll the just-inserted contribution back.
        try {
            for (NativePeer nativePeer : nativePeers) {
                nativePeer.peer().addActionListener(callback);
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback removes listeners on all peers before rethrow with fatal prioritized
            Throwable toThrow = failure;
            for (NativePeer nativePeer : nativePeers) {
                try {
                    nativePeer.peer().removeActionListener(callback);
                } catch (RuntimeException | Error cleanupFailure) {
                    // @containment-exempt: cleanup failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
                }
            }
            throw FatalErrors.propagate(toThrow);
        }
        nativeCallback = callback;
        observerBound = true;
    }

    /** Removes the session observer callback from every captured peer exactly once. */
    private void unbindSessionObserver() {
        if (!observerBound) {
            return;
        }
        // Attempt every captured peer: one throwing peer must never leave later peers bound.
        // The first unchecked removal failure is preserved with its original identity and any
        // subsequent failures are suppressed onto it; the published observer state is cleared
        // after all removal attempts so the session stays retryable.
        Throwable first = null;
        for (NativePeer nativePeer : nativePeers) {
            try {
                nativePeer.peer().removeActionListener(nativeCallback);
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: unbind failure merged across all peers with fatal prioritized
                first = FatalErrors.mergeForCleanup(first, failure);
            }
        }
        nativeCallback = null;
        observerBound = false;
        if (first != null) {
            throw FatalErrors.propagate(first);
        }
    }

    private Object resolveArrow() {
        final Object instance =
                CALL_SITES.getStaticField(resolver, GeneratedMeshToolbarCallSites::meshToolModeInstance);
        if (instance == null) {
            throw new IllegalStateException("mesh-toolbar tool mode is unavailable");
        }
        final Object panel = CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::meshToolModeToolPanel, instance);
        if (panel == null) {
            throw new IllegalStateException("mesh-toolbar tool panel is unavailable");
        }
        final Object arrow = CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::meshToolPanelArrowButton, panel);
        if (arrow == null) {
            throw new IllegalStateException("mesh-toolbar anchor button is unavailable");
        }
        return arrow;
    }

    private List<?> children(final Object container) {
        final Object result = CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::containerChildren, container);
        if (!(result instanceof List<?> list)) {
            throw new IllegalStateException("mesh-toolbar container children are unavailable");
        }
        return List.copyOf(list);
    }

    private int meshInsertionIndex(final List<?> children, final int arrowIndex) {
        int index = arrowIndex + 1;
        while (index < children.size()) {
            final Object name =
                    CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetName, children.get(index));
            if (!(name instanceof String value) || !value.startsWith(MESH_BUTTON_PREFIX)) {
                break;
            }
            index++;
        }
        return index;
    }

    private static int identityIndexOf(final List<?> values, final Object target) {
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index) == target) {
                return index;
            }
        }
        return -1;
    }

    private Icon icon(final String pluginId, final long pluginGeneration, final String path) {
        return ToolbarIconLoader.load(resources, pluginId, pluginGeneration, path);
    }

    /**
     * Paints the themed surface on the whole native tool-details tree that hosts a contributed
     * control.
     *
     * <p>The editor resolves a container background when it builds the container, so the ArtMesh
     * tool-details tab keeps the native colour when a theme changes later. The tab content is one
     * native tree, and theming only the container that receives a contributed control leaves every
     * sibling panel of the same tab native. The tool panel owns the tree root; the anchor container
     * is the fallback root while the host exposes no tool panel.</p>
     *
     * @param fallbackContainer the native container that receives the contributed control
     * @return the Swing peer that roots the themed tree, or {@code null} when this host exposes
     *     none; the contribution stays usable in that case
     */
    private JComponent themeControls(final Object fallbackContainer) {
        final JComponent root = peer(toolPanelOrNull());
        if (root != null) {
            hostSurfaces.paintTree(root);
            return root;
        }
        final JComponent fallback = peer(fallbackContainer);
        if (fallback != null) hostSurfaces.paintTree(fallback);
        return fallback;
    }

    /**
     * Drops one themed tree ownership, restoring the native appearance of the last one.
     *
     * @param root the peer {@link #themeControls(Object)} returned; {@code null} is ignored
     */
    private void releaseControls(final JComponent root) {
        hostSurfaces.releaseTree(root);
    }

    /**
     * The native tool-panel container, or {@code null} while the host shows no mesh tool panel.
     *
     * <p>A button may be contributed before mesh editing starts, so this lookup is optional.</p>
     */
    private Object toolPanelOrNull() {
        try {
            return panelContainer(resolveToolPanel());
        } catch (RuntimeException failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private JComponent peer(final Object widget) {
        if (widget == null) return null;
        try {
            final Object value = CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetJcomponent, widget);
            return value instanceof JComponent component ? component : null;
        } catch (RuntimeException failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Themed presentation is optional: a host without the peer alias keeps native colours.
            return null;
        }
    }

    /**
     * Constructs one host {@code CIcon} value from the given owned Swing icon through the
     * verified {@code icon.create} alias and verifies its exact host type; any mismatch fails
     * closed before container insertion.
     */
    private Object hostIcon(final Icon icon) {
        final Object value = CALL_SITES.instantiate(resolver, GeneratedMeshToolbarCallSites::iconCreate, icon);
        if (!CALL_SITES.matchesType(resolver, GeneratedMeshToolbarCallSites::iconClass, value)) {
            throw new IllegalStateException("mesh-toolbar icon has an unverified host type");
        }
        return value;
    }

    private Object kotlinUnit() {
        return HostKotlinInterop.kotlinUnit(resolver.hostClassLoader(), "mesh-toolbar callback");
    }

    private void refresh(final Object container) {
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetRevalidate, container);
        CALL_SITES.call(resolver, GeneratedMeshToolbarCallSites::widgetRepaint, container);
    }

    private static <T> T onEdt(final Operation<T> operation) {
        return EdtDispatch.call("mesh-toolbar EDT operation", operation::run);
    }

    /**
     * Idempotent removal work: on acceptance timeout the task stays queued and still runs
     * exactly once when the EDT drains, so a closed contribution is never orphaned and the
     * session observer is never leaked.
     */
    private static void onEdtEventually(final Runnable operation) {
        EdtDispatch.runEventually("mesh-toolbar EDT removal", operation);
    }

    @FunctionalInterface
    private interface Operation<T> {
        T run();
    }
}

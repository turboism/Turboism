package dev.turboism.ui.toolbar;

import dev.turboism.core.reflect.HostKotlinInterop;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.ui.host.EdtDispatch;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.Icon;
import javax.swing.JSeparator;

/** Exact Cubism 5.3.02 main-toolbar operations restricted to verified aliases. */
public final class VerifiedMainToolbarHostOperations implements MainToolbarHostOperations {

    /**
     * Cubism's main-toolbar icons are 32×32 and the owning CHBox supplies its native three-pixel
     * inter-child spacing. Keeping contributions at the same footprint avoids the visibly narrower
     * gap caused by shrinking only plugin buttons to 28×28.
     */
    private static final int NATIVE_BUTTON_SIZE = 32;

    private static final String ICON_BUTTON_CREATE = "cubism.ui-main-toolbar.icon-button.create";

    private final VerifiedMemberResolver resolver;
    private final EditorUiPluginResourceRegistry resources;
    private final VerifiedMemberResolver modelingResolver;
    private final ModelingToolbarCoordinator modeling;
    private final java.util.Map<Object, Object> installedParents = new java.util.IdentityHashMap<>();

    /**
     * Creates a new {@code VerifiedMainToolbarHostOperations} instance.
     *
     * @param resolver the resolver
     * @param resources the resources
     */
    public VerifiedMainToolbarHostOperations(
            final VerifiedMemberResolver resolver, final EditorUiPluginResourceRegistry resources) {
        this(resolver, resources, null, null);
    }

    /**
     * Creates a new {@code VerifiedMainToolbarHostOperations} instance.
     *
     * @param resolver the resolver
     * @param resources the resources
     * @param modelingResolver the modeling resolver
     * @param modeling the modeling
     */
    public VerifiedMainToolbarHostOperations(
            final VerifiedMemberResolver resolver,
            final EditorUiPluginResourceRegistry resources,
            final VerifiedMemberResolver modelingResolver,
            final ModelingToolbarCoordinator modeling) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.modelingResolver = modelingResolver;
        this.modeling = modeling;
    }

    @Override
    public Optional<AnchorHandle> anchor(final MainToolbarRegistry.Anchor anchor) {
        Objects.requireNonNull(anchor, "anchor");
        if (anchor == MainToolbarRegistry.Anchor.HOST_BRUSH_SELECTION_TOOL) {
            if (!modelingAuthorized()) return Optional.empty();
            return onEdt(() -> Optional.of(new NativeAnchor(resolveBrushButton())));
        }
        return onEdt(() -> Optional.of(new NativeAnchor(resolveHomeButton())));
    }

    private boolean modelingAuthorized() {
        return modeling != null
                && dev.turboism.mapping.verification.SelectorAdmission.authorizesModelingSelection(modelingResolver);
    }

    @Override
    public Registration onRebuild(final Runnable rebuild) {
        return onEdt(() -> {
            final ToolbarLifecycleWatch watch = new ToolbarLifecycleWatch(
                    this::toolbarIdentity,
                    () -> {
                        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
                            return installedParents.entrySet().stream()
                                    .anyMatch(entry -> handles.widgetParent().invoke(entry.getKey()) != entry.getValue()
                                            || !children(handles, entry.getValue())
                                                    .contains(entry.getKey()));
                        }
                    },
                    rebuild);
            watch.start();
            return watch;
        });
    }

    private ToolbarIdentity toolbarIdentity() {
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
            final Object home = resolveHomeButton(handles);
            final Object brush = modelingAuthorized() ? resolveBrushButton(handles) : null;
            return new ToolbarIdentity(
                    home,
                    handles.widgetParent().invoke(home),
                    brush,
                    brush == null ? null : handles.widgetParent().invoke(brush));
        }
    }

    private record ToolbarIdentity(Object home, Object homeParent, Object brush, Object brushParent) {}

    private Object resolveBrushButton() {
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
            return resolveBrushButton(handles);
        }
    }

    private Object resolveBrushButton(final GeneratedUiToolbarCallSites handles) {
        final Object app = handles.appControllerInstance().invokeStatic();
        final Object frame = handles.appControllerMainFrame().invoke(app);
        final Object view = handles.mainFrameView().invoke(frame);
        try (GeneratedUiToolbarModelingCallSites modelingHandles =
                GeneratedUiToolbarModelingCallSites.bind(modelingResolver)) {
            return modelingHandles.mainFrameViewBrushAnchor().read(view);
        }
    }

    @Override
    public Optional<Registration> addModelingButton(final ModelingToolbarContributionDescriptor contribution) {
        if (!modelingAuthorized()) return Optional.empty();
        return onEdt(() -> {
            final Object anchor = contribution.placement().anchor().isPresent()
                    ? anchor(contribution.placement().anchor().orElseThrow())
                            .map(value -> ((NativeAnchor) value).widget())
                            .orElse(null)
                    : resolveBrushButton();
            if (anchor == null) return Optional.empty();
            return Optional.of(installModelingButton(contribution, anchor));
        });
    }

    private Registration installModelingButton(
            final ModelingToolbarContributionDescriptor descriptor, final Object anchor) {
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver);
                GeneratedUiToolbarModelingCallSites modelingHandles =
                        GeneratedUiToolbarModelingCallSites.bind(modelingResolver)) {
            final Object container = handles.widgetParent().invoke(anchor);
            final List<?> children = children(handles, container);
            final String nativeId = "turboism:modeling:" + descriptor.pluginId() + ":" + descriptor.pluginGeneration()
                    + ":" + descriptor.toolId();
            if (children.stream()
                    .anyMatch(widget -> nativeId.equals(handles.widgetName().invoke(widget)))) {
                throw new IllegalStateException("ordinary tool is already materialized");
            }
            final List<Object> icons = descriptor.icons().stream()
                    .map(path -> handles.iconCreate()
                            .construct(ToolbarIconLoader.load(
                                    resources, descriptor.pluginId(), descriptor.pluginGeneration(), path)))
                    .toList();
            final String create = dev.turboism.mapping.selector.ModelingSelectionSelectorContract.TOGGLE_CREATE;
            final Object callback = modelingResolver.createFunctionalConstructorArgumentProxy(create, 1, ignored -> {
                try {
                    modeling.toggle(descriptor.pluginId(), descriptor.pluginGeneration(), descriptor.toolId());
                } catch (Throwable failure) {
                    dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
                    dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                            "modeling-tool",
                            "activation failed: " + failure.getClass().getSimpleName());
                }
                return kotlinUnit();
            });
            final Object button = modelingHandles.modelingToolToggleCreate().construct(icons.get(0), callback);
            final Object peer = handles.abstractButtonGetJAbstractButton().invoke(button);
            if (!(peer instanceof javax.swing.AbstractButton swingButton)) {
                throw new IllegalStateException("ordinary tool has no verified native button peer");
            }
            handles.abstractButtonSetIcon().invoke(button, icons.get(0));
            handles.abstractButtonSetPressedIcon().invoke(button, icons.get(1));
            modelingHandles.modelingToolSetRolloverIcon().invoke(button, icons.get(2));
            handles.abstractButtonSetSelectedIcon().invoke(button, icons.get(3));
            handles.abstractButtonSetDisabledIcon().invoke(button, icons.get(4));
            handles.abstractButtonSetDisabledSelectedIcon().invoke(button, icons.get(5));
            swingButton.setRolloverEnabled(true);
            // Native tool buttons keep keyboard focus on the canvas. Otherwise Space release toggles
            // this button after a pan, and FlatLaf paints a persistent focus outline around the icon.
            swingButton.setFocusable(false);
            swingButton.setFocusPainted(false);
            swingButton.setBorderPainted(false);
            handles.widgetSetName().invoke(button, nativeId);
            handles.widgetSetTooltip().invoke(button, descriptor.label());
            handles.widgetSetPrefWidth().invoke(button, NATIVE_BUTTON_SIZE);
            handles.widgetSetPrefHeight().invoke(button, NATIVE_BUTTON_SIZE);
            final AtomicBoolean closed = new AtomicBoolean();
            final Runnable synchronize = () -> {
                if (closed.get()) return;
                onEdt(() -> {
                    final boolean selected = modeling.isActive(
                            descriptor.pluginId(), descriptor.pluginGeneration(), descriptor.toolId());
                    try (GeneratedUiToolbarCallSites syncHandles = GeneratedUiToolbarCallSites.bind(resolver)) {
                        syncHandles.abstractButtonSetSelected().invoke(button, selected);
                    }
                    swingButton.setEnabled(selected || modeling.isEligible());
                    if (selected) clearNativeToolHighlights();
                    return null;
                });
            };
            final List<javax.swing.AbstractButton> nativePeers = nativeToolPeers(handles, modelingHandles);
            final Registration nativeState = watchNativeSelection(
                    nativePeers,
                    () -> modeling.isActive(descriptor.pluginId(), descriptor.pluginGeneration(), descriptor.toolId()),
                    this::clearNativeToolHighlights);
            final Registration state = modeling.onStateChanged(synchronize);
            try {
                synchronize.run();
                handles.containerAdd()
                        .invoke(
                                container,
                                button,
                                insertionIndex(
                                        children,
                                        descriptor.placement(),
                                        anchor,
                                        widget -> handles.widgetJComponent().invoke(widget) instanceof JSeparator));
                refresh(handles, container);
                installedParents.put(button, container);
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: cleanups run before rethrow with fatal prioritized
                Throwable toThrow = failure;
                state.close();
                nativeState.close();
                try {
                    handles.containerRemove().invoke(container, button);
                } catch (RuntimeException | Error cleanup) {
                    // @containment-exempt: cleanup failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanup);
                }
                throw FatalErrors.propagate(toThrow);
            }
            return () -> {
                if (!closed.compareAndSet(false, true)) return;
                state.close();
                nativeState.close();
                onEdtEventually(() -> {
                    // Registrations own activation leases. Reconciliation only replaces the widget;
                    // removing an old generation's widget must not deactivate a newer registration.
                    try (GeneratedUiToolbarCallSites closeHandles = GeneratedUiToolbarCallSites.bind(resolver)) {
                        closeHandles.containerRemove().invoke(container, button);
                        installedParents.remove(button);
                        refresh(closeHandles, container);
                    }
                });
            };
        }
    }

    private List<javax.swing.AbstractButton> nativeToolPeers() {
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver);
                GeneratedUiToolbarModelingCallSites modelingHandles =
                        GeneratedUiToolbarModelingCallSites.bind(modelingResolver)) {
            return nativeToolPeers(handles, modelingHandles);
        }
    }

    private List<javax.swing.AbstractButton> nativeToolPeers(
            final GeneratedUiToolbarCallSites handles, final GeneratedUiToolbarModelingCallSites modelingHandles) {
        return nativeToolButtons(handles, modelingHandles).stream()
                .map(widget -> handles.abstractButtonGetJAbstractButton().invoke(widget))
                .map(peerButton -> {
                    if (!(peerButton instanceof javax.swing.AbstractButton abstractButton))
                        throw new IllegalStateException("native tool has no verified button peer");
                    return abstractButton;
                })
                .toList();
    }

    static Registration watchNativeSelection(
            List<javax.swing.AbstractButton> buttons, java.util.function.BooleanSupplier active, Runnable clear) {
        final AtomicBoolean disposed = new AtomicBoolean();
        final boolean[] clearing = {false};
        final javax.swing.event.ChangeListener listener = event -> {
            if (disposed.get()
                    || clearing[0]
                    || !((javax.swing.AbstractButton) event.getSource()).isSelected()
                    || !active.getAsBoolean()) return;
            clearing[0] = true;
            try {
                clear.run();
            } finally {
                clearing[0] = false;
            }
        };
        buttons.forEach(button -> button.addChangeListener(listener));
        return () -> {
            if (!disposed.compareAndSet(false, true)) return;
            onEdtEventually(() -> buttons.forEach(button -> button.removeChangeListener(listener)));
        };
    }

    void clearNativeToolHighlights() {
        clearNativeSelection(nativeToolPeers());
    }

    static void clearNativeSelection(List<javax.swing.AbstractButton> buttons) {
        for (javax.swing.AbstractButton button : buttons) {
            // A grouped ToggleButtonModel rejects setSelected(false) for its current selection.
            // Clear the owning group through the verified Swing peer without changing membership.
            if (button.getModel() instanceof javax.swing.DefaultButtonModel model && model.getGroup() != null)
                model.getGroup().clearSelection();
            button.setSelected(false);
        }
    }

    private List<Object> nativeToolButtons(
            final GeneratedUiToolbarCallSites handles, final GeneratedUiToolbarModelingCallSites modelingHandles) {
        final Object app = modelingHandles.appControllerInstance().invokeStatic();
        final Object frame = modelingHandles.appControllerMainFrame().invoke(app);
        final Object raw = modelingHandles.mainFrameToolButtons().invoke(frame);
        if (!(raw instanceof java.util.Map<?, ?> peers))
            throw new IllegalStateException("native tool buttons are unavailable");
        final java.util.Set<Object> buttons = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        buttons.addAll(peers.values());
        // Modeling and animation register different arrow buttons under the same native group.
        // The animator registration overwrites the map entry, so clear the modeling peer directly.
        final Object view = handles.mainFrameView().invoke(frame);
        final Object modelingArrow = modelingHandles.mainFrameViewArrowButton().read(view);
        buttons.add(modelingArrow);
        return List.copyOf(buttons);
    }

    @Override
    public Registration addButton(
            final MainToolbarContributionDescriptor contribution,
            final Optional<AnchorHandle> anchor,
            final Runnable action) {
        Objects.requireNonNull(contribution, "contribution");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(action, "action");
        return onEdt(() -> installButton(contribution, anchor, action));
    }

    private Registration installButton(
            final MainToolbarContributionDescriptor contribution,
            final Optional<AnchorHandle> anchor,
            final Runnable action) {
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
            final Object semanticAnchor =
                    anchor.map(value -> ((NativeAnchor) value).widget()).orElse(null);
            final Object homeButton = semanticAnchor == null ? resolveHomeButton(handles) : semanticAnchor;
            final Object container = handles.widgetParent().invoke(homeButton);
            if (container == null) {
                throw new IllegalStateException("main-toolbar anchor parent is unavailable");
            }
            final List<?> children = children(handles, container);
            final String nativeId = contribution.pluginId() + ":" + contribution.contributionId();
            if (children.stream()
                    .anyMatch(widget -> nativeId.equals(handles.widgetName().invoke(widget)))) {
                throw new IllegalStateException("main-toolbar contribution is already materialized");
            }

            final boolean dark = ToolbarIconLoader.isDarkTheme();
            final String normalPath = dark && contribution.icons().dark().isPresent()
                    ? contribution.icons().dark().get()
                    : contribution.icons().normal();
            final Icon normal = icon(contribution.pluginId(), normalPath);
            final Object callback =
                    resolver.createFunctionalConstructorArgumentProxy(ICON_BUTTON_CREATE, 1, ignored -> {
                        action.run();
                        return kotlinUnit();
                    });
            final Object button = handles.iconButtonCreate().construct(normal, callback);
            handles.widgetSetName().invoke(button, nativeId);
            handles.widgetSetTooltip().invoke(button, contribution.tooltip());
            handles.widgetSetPrefWidth().invoke(button, NATIVE_BUTTON_SIZE);
            handles.widgetSetPrefHeight().invoke(button, NATIVE_BUTTON_SIZE);
            contribution
                    .icons()
                    .hover()
                    .ifPresent(path -> handles.iconButtonSetRolloverIcon()
                            .invoke(button, handles.iconCreate().construct(icon(contribution.pluginId(), path))));

            final int index = insertionIndex(
                    children,
                    contribution.placement(),
                    homeButton,
                    widget -> handles.widgetJComponent().invoke(widget) instanceof JSeparator);
            handles.containerAdd().invoke(container, button, index);
            refresh(handles, container);
            installedParents.put(button, container);
            final AtomicBoolean closed = new AtomicBoolean();
            return () -> {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                onEdtEventually(() -> {
                    try (GeneratedUiToolbarCallSites closeHandles = GeneratedUiToolbarCallSites.bind(resolver)) {
                        closeHandles.containerRemove().invoke(container, button);
                        installedParents.remove(button);
                        refresh(closeHandles, container);
                    }
                });
            };
        }
    }

    private Object resolveHomeButton() {
        try (GeneratedUiToolbarCallSites handles = GeneratedUiToolbarCallSites.bind(resolver)) {
            return resolveHomeButton(handles);
        }
    }

    private Object resolveHomeButton(final GeneratedUiToolbarCallSites handles) {
        final Object app = handles.appControllerInstance().invokeStatic();
        final Object mainFrame = handles.appControllerMainFrame().invoke(app);
        if (mainFrame == null) {
            throw new IllegalStateException("Cubism main frame is not ready");
        }
        final Object view = handles.mainFrameView().invoke(mainFrame);
        if (view == null) {
            throw new IllegalStateException("Cubism main-frame view is not ready");
        }
        final Object home = handles.mainFrameViewHomeButton().invoke(view);
        if (home == null) {
            throw new IllegalStateException("Cubism home toolbar anchor is not ready");
        }
        return home;
    }

    private List<?> children(final GeneratedUiToolbarCallSites handles, final Object container) {
        final Object result = handles.containerChildren().invoke(container);
        if (!(result instanceof List<?> list)) {
            throw new IllegalStateException("main-toolbar container children are unavailable");
        }
        return List.copyOf(list);
    }

    /**
     * Resolves a semantic placement without splitting Cubism's native Home group divider.
     *
     * <p>The exact 5.2.03 and 5.3.02 {@code CEMainFrame.cx} resources place a vertical
     * {@code CSeparator} immediately after the native Home button. AFTER contributions belong on
     * the far side of that host-owned boundary. Later contributions still insert at that same group
     * start, so the authority's ascending order yields the requested right-to-left visual order.</p>
     */
    static int nativeButtonSize() {
        return NATIVE_BUTTON_SIZE;
    }

    static int insertionIndex(
            final List<?> children,
            final MainToolbarRegistry.Placement placement,
            final Object homeButton,
            final java.util.function.Predicate<Object> separator) {
        Objects.requireNonNull(children, "children");
        Objects.requireNonNull(placement, "placement");
        Objects.requireNonNull(separator, "separator");
        return switch (placement.position()) {
            case FIRST -> 0;
            case LAST -> -1;
            case BEFORE -> requiredAnchorIndex(children, homeButton);
            case AFTER ->
                placement.anchor().orElse(null) == MainToolbarRegistry.Anchor.HOST_BRUSH_SELECTION_TOOL
                        ? requiredAnchorIndex(children, homeButton) + 1
                        : afterHomeBoundary(children, homeButton, separator);
        };
    }

    private static int afterHomeBoundary(
            final List<?> children, final Object homeButton, final java.util.function.Predicate<Object> separator) {
        final int next = requiredAnchorIndex(children, homeButton) + 1;
        return next < children.size() && separator.test(children.get(next)) ? next + 1 : next;
    }

    private static int requiredAnchorIndex(final List<?> children, final Object anchor) {
        final int index = children.indexOf(anchor);
        if (index < 0) {
            throw new IllegalStateException("main-toolbar anchor is not a child of its parent");
        }
        return index;
    }

    private Icon icon(final String pluginId, final String path) {
        return ToolbarIconLoader.load(resources, pluginId, path);
    }

    private Object kotlinUnit() {
        return HostKotlinInterop.kotlinUnit(resolver.hostClassLoader(), "toolbar callback");
    }

    private void refresh(final GeneratedUiToolbarCallSites handles, final Object container) {
        handles.widgetRevalidate().invoke(container);
        handles.widgetRepaint().invoke(container);
    }

    private static <T> T onEdt(final Operation<T> operation) {
        return EdtDispatch.call("main-toolbar EDT operation", operation::run);
    }

    /**
     * Idempotent removal work: on acceptance timeout the task stays queued and still runs
     * exactly once when the EDT drains, so a closed contribution is never orphaned.
     */
    private static void onEdtEventually(final Runnable operation) {
        EdtDispatch.runEventually("main-toolbar EDT removal", operation);
    }

    private record NativeAnchor(Object widget) implements AnchorHandle {
        private NativeAnchor {
            Objects.requireNonNull(widget, "widget");
        }
    }

    @FunctionalInterface
    private interface Operation<T> {
        T run();
    }
}

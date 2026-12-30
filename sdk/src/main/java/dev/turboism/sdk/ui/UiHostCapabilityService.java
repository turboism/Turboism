package dev.turboism.sdk.ui;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextSourceSnapshot;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.sdk.ui.toolbar.PaletteToolbarRegistry;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * UI-host service surface for SDK-only plugins.
 *
 * <p>Plugins submit descriptors and receive registration handles or SDK-safe
 * values. Implementations own host UI adaptation, scheduling, placement,
 * disposal, and file/dialog/status behavior. This API must not expose Swing,
 * AWT, Cubism host widgets, native handles, or raw host objects.</p>
 */
public interface UiHostCapabilityService {

    /**
     * Registers a canvas overlay contribution. Closing the returned {@link Registration}
     * removes the overlay.
     *
     * @param contribution the contribution
     * @return the contribute overlay
     */
    Registration contributeOverlay(OverlayContribution contribution);

    /**
     * Reports whether the host's native canvas overlay rendering and pointer-dispatch bridges are
     * verified and ready. Hosts without a verified bridge report
     * {@link CanvasOverlayCapabilityStatus#UNAVAILABLE}.
     *
     * @return current canvas overlay capability readiness
     */
    default CanvasOverlayCapabilityStatus canvasOverlayCapabilities() {
        return CanvasOverlayCapabilityStatus.UNAVAILABLE;
    }

    /**
     * Opens a live, event-driven canvas overlay surface for publishing declarative geometry scenes
     * and receiving canvas-space pointer and drag-cancellation events.
     *
     * <p>Requires {@code turboism.ui.overlay.contribute}. Hosts without a verified canvas overlay
     * bridge fail closed with {@link UnsupportedOperationException}.</p>
     *
     * @param contribution overlay identity, anchor, and priority metadata
     * @return a live surface handle whose {@code close()} removes the overlay and detaches its geometry
     * @throws UnsupportedOperationException when the host has no verified canvas overlay surface
     */
    default CanvasOverlaySurface openCanvasOverlay(final OverlayContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        throw new UnsupportedOperationException("canvas overlay surface is unavailable");
    }

    /**
     * Registers a bounding-box overlay button contribution. Closing the returned
     * {@link Registration} removes the button.
     *
     * @param contribution the contribution
     * @return the contribute bounding box overlay button
     */
    Registration contributeBoundingBoxOverlayButton(BoundingBoxOverlayButton contribution);

    /**
     * Returns a snapshot of the typed source context that a host context-menu or UI
     * invocation is currently attached to.
     *
     * @return the context source
     */
    ContextSourceSnapshot contextSource();

    /**
     * Returns an immutable reading of the modeling viewport at call time.
     *
     * @return the viewport
     */
    ViewportSnapshot viewport();

    /**
     * Opens a bounded runtime-rendered dialog described by {@code request}. Closing the
     * returned {@link Registration} dismisses the dialog.
     *
     * @param request the request
     * @return the open dialog
     */
    Registration openDialog(DialogRequest request);

    /**
     * Requests a yes/no confirmation for the given dialog descriptor.
     *
     * <p>Implementations must perform the same permission checks as
     * {@link #openDialog(DialogRequest)} and must not expose host widgets.
     * Returning {@code false} means the user declined or the host cancelled.</p>
     *
     * @param request the request
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    boolean confirmDialog(DialogRequest request);

    /**
     * Opens a bounded runtime-rendered choice dialog without blocking the caller.
     *
     * <p>Returns immediately after scheduling the dialog on the UI thread. The
     * listener receives the selected option id and the secondary action id (or
     * {@code null}s for accept/cancel) once the user closes the dialog.</p>
     * @throws UnsupportedOperationException on implementations without a verified choice-dialog surface
     * @param request the request
     * @param listener the listener
     */
    default void openChoiceDialog(final ChoiceDialogRequest request, final ChoiceDialogResultListener listener) {
        throw new UnsupportedOperationException("async choice dialogs are not available");
    }

    /**
     * Opens a bounded runtime-rendered single-choice dialog.
     * @throws UnsupportedOperationException on implementations without a verified choice-dialog surface
     * @param request the request
     * @return an optional choose
     */
    default Optional<String> choose(final ChoiceDialogRequest request) {
        throw new UnsupportedOperationException("choice dialogs are not available");
    }

    /**
     * Contributes a runtime-rendered panel owned by the calling plugin. Control action IDs
     * resolve through that plugin's {@code ActionRegistry}; closing the returned
     * {@link Registration} removes the panel.
     *
     * @param contribution the contribution
     * @return the contribute embedded panel
     */
    Registration contributeEmbeddedPanel(EmbeddedPanelContribution contribution);

    /**
     * Contributes a runtime-rendered board over the empty modeling viewport.
     *
     * <p>The runtime owns the placement: the board is shown only while no document is open
     * and is hidden as soon as a project loads. Implementations that do not provide a
     * verified viewport surface fail closed.</p>
     *
     * @param contribution the viewport board content; its {@code placement} is interpreted
     *     as {@code viewport} regardless of the supplied value
     * @return a registration whose {@code close()} removes the board
     * @throws UnsupportedOperationException when the host has no viewport board surface
     */
    default Registration contributeRecentProjectBoard(final EmbeddedPanelContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        throw new UnsupportedOperationException("recent-project board is unavailable");
    }

    /**
     * Opens the host's native New Animation flow. The host may show its own dialog; the method
     * returns after the native action has been dispatched. Requires
     * {@code turboism.cubism.model.write}.
     *
     * @return {@code true} when the native New Animation action was dispatched
     * @throws UnsupportedOperationException when the host has no verified New Animation surface
     */
    default boolean createNewAnimationProject() {
        throw new UnsupportedOperationException("new animation project is unavailable");
    }

    /**
     * Contributes a toolkit-neutral control to the shared Turboism settings window.
     * Requires {@code turboism.ui.settings.contribute}; the registration is owned
     * by the calling plugin's disposable scope.
     * @throws UnsupportedOperationException on implementations without a verified settings surface
     * @param contribution the contribution
     * @return the contribute settings
     */
    default Registration contributeSettings(final dev.turboism.sdk.ui.settings.SettingsContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        throw new UnsupportedOperationException("settings contribution is unavailable");
    }

    /**
     * Activates an embedded panel owned by the calling plugin.
     *
     * <p>Hosts that do not provide a verified panel surface fail closed.</p>
     * @throws UnsupportedOperationException on implementations without a verified embedded-panel surface
     * @param panelId the panel ID
     */
    default void activateEmbeddedPanel(final EmbeddedPanelId panelId) {
        throw new UnsupportedOperationException("embedded-panel activation is unavailable");
    }

    /**
     * Activates an embedded panel owned by the calling plugin as a floating
     * window (Photoshop-style popup). Hosts that do not provide a verified
     * floating surface fail closed to plain activation.
     *
     * @param panelId the panel ID
     */
    default void activateEmbeddedPanelFloating(final EmbeddedPanelId panelId) {
        activateEmbeddedPanel(panelId);
    }

    /**
     * Returns the live native and custom palette tabs docked in the current workspace.
     *
     * <p>Hosts without a verified dock surface return an empty list.</p>
     *
     * @return the list palette tabs
     */
    default List<PaletteTabInfo> listPaletteTabs() {
        return List.of();
    }

    /**
     * Borrows a live workspace palette tab into the shared vertical-toolbar flyout.
     *
     * <p>Closing the returned {@link Registration} dismisses the flyout and returns the live
     * palette component to its original dock container. Opening another palette reuses the
     * same flyout window.</p>
     *
     * @throws UnsupportedOperationException when the host has no verified palette-flyout surface
     * @param request the request
     * @return the open palette flyout
     */
    default Registration openPaletteFlyout(final PaletteFlyoutRequest request) {
        Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("palette flyout is unavailable");
    }

    /**
     * Injects a collapsible section into an existing embedded panel (including the
     * Turboism tab {@code turboism.panel.main}).
     *
     * <p>Injected sections are appended after the panel's declared content during
     * render synthesis and ordered by {@code order} then {@code sectionId}.
     * Hosts that do not provide a verified panel surface fail closed.</p>
     * @throws UnsupportedOperationException on implementations without a verified embedded-panel surface
     * @param contribution the contribution
     * @return the contribute collapsible section
     */
    default Registration contributeCollapsibleSection(final CollapsibleSectionContribution contribution) {
        throw new UnsupportedOperationException("collapsible-section contribution is unavailable");
    }

    /**
     * Shows the host file-selection dialog described by {@code request} and returns the chosen
     * path text, or empty when the user cancelled.
     *
     * @param request the request
     * @return an optional request file
     */
    Optional<String> requestFile(FileChooserRequest request);

    /**
     * Opens a live, host-rendered progress dialog described by {@code request}.
     *
     * <p>Requires {@code turboism.ui.dialog.contribute}. Closing the returned handle
     * disposes the dialog idempotently, and plugin teardown disposes any open progress
     * dialog automatically.</p>
     *
     * @param request validated progress dialog descriptor
     * @return a live progress handle whose {@code close()} disposes the dialog
     * @throws UnsupportedOperationException when the host has no verified progress-dialog surface
     */
    default ProgressDialogHandle openProgressDialog(final ProgressDialogRequest request) {
        Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("progress dialogs are not available");
    }

    /**
     * Opens a multi-page frameless card window described by {@code request}.
     *
     * <p>Requires {@code turboism.ui.dialog.contribute}. Closing the returned registration
     * disposes the card window without firing the user-dismissal callback; plugin teardown
     * disposes open card windows automatically.</p>
     *
     * @param request validated card window descriptor
     * @return a registration whose {@code close()} disposes the card window
     * @throws UnsupportedOperationException when the host has no verified card-window surface
     */
    default Registration openCardWindow(final CardWindowRequest request) {
        Objects.requireNonNull(request, "request");
        throw new UnsupportedOperationException("card windows are not available");
    }

    /**
     * Reports the host's active color theme mode (Cubism light/dark). Used by
     * plugins to filter base-compatible options such as theme packages.
     *
     * @return the current color mode
     */
    default UiHostColorMode currentColorMode() {
        return UiHostColorMode.LIGHT;
    }

    /**
     * Returns the immutable semantic theme token snapshot for the host's active color mode.
     *
     * @return semantic theme color tokens matching {@link #currentColorMode()}
     */
    default UiThemeTokens themeTokens() {
        return themeTokens(currentColorMode());
    }

    /**
     * Returns the immutable semantic theme token snapshot for the requested color mode.
     *
     * @param mode target color mode, or {@code null} to use {@link #currentColorMode()}
     * @return semantic theme color tokens for {@code mode}
     */
    default UiThemeTokens themeTokens(final UiHostColorMode mode) {
        return UiThemeTokens.forMode(mode == null ? currentColorMode() : mode);
    }

    /**
     * Returns the Cubism Editor UI language in effect for this process — the
     * language Cubism applied from {@code File → Environment Settings → General →
     * Language} — used by plugins to select localized presentation.
     *
     * <p>Returns the <b>effective UI language</b>: zh builds are normalized to
     * {@code zh-Hans}/{@code zh-Hant} (zh-CN/zh-SG → zh-Hans, zh-TW/zh-HK/zh-MO →
     * zh-Hant, other script-less zh such as the Wine-rewritten zh-US → zh-Hans);
     * non-zh languages are returned unchanged. The launcher's
     * {@code -Duser.language} only selects the build's language version and may be
     * rewritten by Proton/Wine (e.g. {@code zh-US}); it does not track the host
     * setting.</p>
     *
     * @return the current effective Cubism UI language, never {@code null}
     */
    default java.util.Locale hostLocale() {
        return java.util.Locale.getDefault();
    }

    /**
     * Opens the host file manager at the given plugin storage directory.
     * Implementations must confine the resolved directory to the plugin's
     * storage roots and fail closed when the host cannot open directories.
     * @throws UnsupportedOperationException on implementations that cannot open directories
     * @param directory the directory
     */
    default void openDirectory(final dev.turboism.sdk.storage.StoragePath directory) {
        throw new UnsupportedOperationException("open-directory is not available");
    }

    /**
     * Opens a bounded runtime-rendered form dialog (text and color fields)
     * without blocking the caller. The listener receives the field values when
     * the user accepts, a secondary action id when one is pressed, or an empty
     * map on cancel.
     * @throws UnsupportedOperationException on implementations without a verified form-dialog surface
     * @param request the request
     * @param listener the listener
     */
    default void openFormDialog(final FormDialogRequest request, final FormDialogResultListener listener) {
        throw new UnsupportedOperationException("form dialogs are not available");
    }

    /**
     * Opens a non-blocking preview table with runtime-resolved native icons. Requires
     * {@code turboism.ui.dialog.contribute}. Closing the returned registration cancels the dialog.
     * The runtime owns all widgets; result values contain only stable row identities.
     *
     * @param request the request
     * @param listener the listener
     * @return the open selection table dialog
     */
    default Registration openSelectionTableDialog(
            final SelectionTableDialogRequest request, final SelectionTableDialogResultListener listener) {
        throw new UnsupportedOperationException("selection table dialogs are unavailable");
    }

    /**
     * Opens the same preview table with a footer control at the left of the accept and cancel
     * buttons, and rebuilds the rows whenever the footer choice changes.
     *
     * <p>Requires {@code turboism.ui.dialog.contribute}. A host without footer support shows the
     * plain table, so a caller keeps one preview either way.</p>
     *
     * @param request the preview table description
     * @param footer the footer control and its row rebuild
     * @param listener receives the accepted flag and the accepted row ids
     * @return a registration whose {@code close()} cancels the dialog
     * @throws UnsupportedOperationException on implementations without a selection table surface
     */
    default Registration openSelectionTableDialog(
            final SelectionTableDialogRequest request,
            final SelectionTableFooter footer,
            final SelectionTableDialogResultListener listener) {
        SelectionTableFooter.requireValid(footer);
        return openSelectionTableDialog(request, listener);
    }

    /**
     * Opens a bounded runtime-rendered color picker without blocking the caller.
     * The listener receives {@code true} with a canonical {@code #RRGGBB} value
     * when the user confirms, or {@code false} with {@code null} on cancel.
     * {@code initialColorHex} may be {@code null} or a canonical {@code #RRGGBB}
     * value; invalid values fall back to the picker default.
     * @throws UnsupportedOperationException on implementations without a verified color-picker surface
     * @param id the ID
     * @param title the title
     * @param initialColorHex the initial color hex
     * @param listener the listener
     */
    default void openColorPicker(
            final String id,
            final String title,
            final String initialColorHex,
            final ColorPickerResultListener listener) {
        throw new UnsupportedOperationException("color pickers are not available");
    }

    /**
     * Replaces the current ordinary bottom-status message and records the same
     * message through the calling plugin's framework logger. Compact resident
     * metrics retain their own keyed slots.
     *
     * @param notification validated status message and severity
     * @return a handle that dismisses this message only while it remains current
     */
    Registration notifyStatus(StatusNotification notification);

    /**
     * Shows a native Cubism hint over the drawing area.
     *
     * <p>The host owns the native lower-right placement and visual theme. The
     * notification id is a stable replacement key, and the returned registration
     * dismisses only the keyed hint that is still current.</p>
     *
     * @param notification validated native canvas-hint request
     * @return a handle that dismisses the keyed hint
     * @throws UnsupportedOperationException on implementations without a verified canvas-hint surface
     */
    default CanvasHintHandle notifyCanvasHint(final CanvasHintNotification notification) {
        Objects.requireNonNull(notification, "notification");
        throw new UnsupportedOperationException("canvas hints are not available");
    }

    /**
     * Shows a native Cubism hint that dismisses itself when the user clicks it.
     *
     * <p>This is a convenience wrapper over
     * {@link #notifyCanvasHint(CanvasHintNotification)}: it attaches a click action that
     * closes the returned registration, so the common "click to acknowledge" case needs
     * no handle bookkeeping in the plugin. A click replaces any action the notification
     * already carried, and the returned registration still dismisses the hint explicitly.</p>
     *
     * @param notification validated native canvas-hint request
     * @return a handle that dismisses the keyed hint
     */
    default CanvasHintHandle notifyDismissibleCanvasHint(final CanvasHintNotification notification) {
        Objects.requireNonNull(notification, "notification");
        final AtomicReference<CanvasHintHandle> handle = new AtomicReference<>();
        final AtomicBoolean clicked = new AtomicBoolean();
        final CanvasHintHandle registration = notifyCanvasHint(notification.withOnClick(() -> {
            clicked.set(true);
            final CanvasHintHandle current = handle.get();
            if (current != null) {
                current.close();
            }
        }));
        handle.set(registration);
        if (clicked.get()) {
            // A click that raced the handle publication must still dismiss the hint.
            registration.close();
        }
        return registration;
    }

    /**
     * Shows a native Cubism hint and keeps it on screen while {@code condition} holds.
     *
     * <p>This is the SDK-level equivalent of the native pattern where a re-validation
     * routine re-issues the same keyed hint while a problem persists: the hint is
     * renewed on {@code cadence} and clears itself once the condition reports false,
     * so the caller never tracks a handle. See
     * {@link ConditionalCanvasHint#whileTrue(UiScheduler, UiHostCapabilityService,
     * CanvasHintNotification, java.util.function.BooleanSupplier, java.time.Duration)}.</p>
     *
     * @param scheduler the plugin's UI scheduler, used to evaluate the condition
     * @param notification validated native canvas-hint request
     * @param condition evaluated on each tick; the hint stays while it returns true
     * @return a handle that stops the watch and clears the hint
     * @deprecated Since 0.70.20. Periodic UI-thread polling for canvas hints is deprecated.
     *     Subscribe to state-change events and manage persistent hints with
     *     {@link #notifyCanvasHint(CanvasHintNotification)} or
     *     {@link #notifyDismissibleCanvasHint(CanvasHintNotification)} using
     *     {@link CanvasHintNotification#UNTIL_DISMISSED} and {@link CanvasHintHandle#close()}.
     */
    @Deprecated(since = "0.70.20", forRemoval = false)
    default Registration showCanvasHintWhile(
            final UiScheduler scheduler,
            final CanvasHintNotification notification,
            final java.util.function.BooleanSupplier condition) {
        return ConditionalCanvasHint.whileTrue(scheduler, this, notification, condition);
    }

    /**
     * Contributes one context-menu entry. Closing the returned {@link Registration} removes
     * the entry; see {@link ContextMenuRegistry#contribute}.
     *
     * @param contribution the contribution
     * @return the contribute context menu
     */
    Registration contributeContextMenu(ContextMenuRegistry.ContextMenuContribution contribution);

    /**
     * Contributes one main-toolbar item. Closing the returned {@link Registration} removes
     * the item.
     *
     * @param contribution the contribution
     * @return the contribute main toolbar
     */
    Registration contributeMainToolbar(MainToolbarRegistry.MainToolbarContribution contribution);

    /**
     * Contributes one palette-toolbar item. Closing the returned {@link Registration} removes
     * the item.
     *
     * @param contribution the contribution
     * @return the contribute palette toolbar
     */
    Registration contributePaletteToolbar(PaletteToolbarRegistry.PaletteToolbarContribution contribution);

    /**
     * Contributes a vertical icon tool strip to the left or right of the
     * modeling canvas. Hosts that do not provide a verified surface fail
     * closed.
     * @throws UnsupportedOperationException on implementations without a verified toolbar surface
     * @param contribution the contribution
     * @return the contribute vertical toolbar
     */
    default Registration contributeVerticalToolbar(final VerticalToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        throw new UnsupportedOperationException("vertical-toolbar contribution is unavailable");
    }

    /**
     * Contributes a horizontal icon tool strip above or below the modeling
     * canvas. Hosts that do not provide a verified surface fail closed.
     * @throws UnsupportedOperationException on implementations without a verified toolbar surface
     * @param contribution the contribution
     * @return the contribute horizontal toolbar
     */
    default Registration contributeHorizontalToolbar(final HorizontalToolbarContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        throw new UnsupportedOperationException("horizontal-toolbar contribution is unavailable");
    }

    /**
     * Contributes a declarative, runtime-rendered horizontal strip above or below the modeling
     * canvas. Re-contributing with the same {@code contributionId} updates the rendered
     * {@link PanelView} in place. Hosts that do not provide a verified toolbar surface fail closed.
     *
     * @throws UnsupportedOperationException on implementations without a verified toolbar surface
     * @param contribution the horizontal panel contribution
     * @return a registration whose {@code close()} removes the strip
     */
    default Registration contributeHorizontalPanel(final HorizontalPanelContribution contribution) {
        Objects.requireNonNull(contribution, "contribution");
        throw new UnsupportedOperationException("horizontal-panel contribution is unavailable");
    }

    /**
     * Contributes a keyword filter box to a palette tab toolbar.
     *
     * <p>Hosts that do not provide a verified palette filter surface fail
     * closed with {@link UnsupportedOperationException}.</p>
     * @throws UnsupportedOperationException on implementations without a verified palette-filter surface
     * @param contribution the contribution
     * @return the contribute palette filter
     */
    default Registration contributePaletteFilter(PaletteFilterRegistry.PaletteFilterContribution contribution) {
        throw new UnsupportedOperationException("palette filter contribution is unavailable");
    }

    /**
     * Subscribes to host UI readiness notifications fired when the host's viewport panel and menu
     * surfaces become ready (including when those host surfaces materialize during cold start).
     *
     * <p>If the UI host is already ready when this method is called, the listener is notified
     * promptly. Closing the returned {@link Registration} unsubscribes the listener.</p>
     *
     * @param listener callback invoked when the host UI becomes ready
     * @return a registration whose {@code close()} cancels the subscription
     */
    default Registration onUiHostReady(final Runnable listener) {
        Objects.requireNonNull(listener, "listener");
        return () -> {};
    }

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static UiHostCapabilityService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: unsupported calls throw a stable {@link UnsupportedOperationException}; and queries report empty results. */
    enum Unavailable implements UiHostCapabilityService {
        /** Instance option. */
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration contributeOverlay(final OverlayContribution contribution) {
            throw unavailable();
        }

        @Override
        public Registration contributeBoundingBoxOverlayButton(final BoundingBoxOverlayButton contribution) {
            throw unavailable();
        }

        @Override
        public ContextSourceSnapshot contextSource() {
            throw unavailable();
        }

        @Override
        public ViewportSnapshot viewport() {
            throw unavailable();
        }

        @Override
        public Registration openDialog(final DialogRequest request) {
            throw unavailable();
        }

        @Override
        public boolean confirmDialog(final DialogRequest request) {
            throw unavailable();
        }

        @Override
        public Registration contributeEmbeddedPanel(final EmbeddedPanelContribution contribution) {
            throw unavailable();
        }

        @Override
        public Optional<String> requestFile(final FileChooserRequest request) {
            return Optional.empty();
        }

        @Override
        public Registration notifyStatus(final StatusNotification notification) {
            throw unavailable();
        }

        @Override
        public Registration contributeContextMenu(final ContextMenuRegistry.ContextMenuContribution contribution) {
            throw unavailable();
        }

        @Override
        public Registration contributeMainToolbar(final MainToolbarRegistry.MainToolbarContribution contribution) {
            throw unavailable();
        }

        @Override
        public Registration contributePaletteToolbar(
                final PaletteToolbarRegistry.PaletteToolbarContribution contribution) {
            throw unavailable();
        }

        private static UnsupportedOperationException unavailable() {
            return new UnsupportedOperationException("uiHost service is not available");
        }
    }
}

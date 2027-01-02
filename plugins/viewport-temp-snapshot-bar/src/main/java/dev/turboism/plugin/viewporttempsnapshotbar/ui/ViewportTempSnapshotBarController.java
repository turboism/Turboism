package dev.turboism.plugin.viewporttempsnapshotbar.ui;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotState;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.HorizontalToolbarContribution;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.toolbar.HorizontalPanelContribution;
import dev.turboism.sdk.ui.toolbar.HorizontalStripView;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Purely event-driven coordinator for the modeling viewport temporary snapshot bar.
 *
 * <p>No timers or background polling loops are used: all updates are driven by
 * {@link ModelingTempSnapshotLifecycleEvent.After}, {@link ProjectDocumentLifecycleEvent.After},
 * {@link UiHostCapabilityService#onUiHostReady}, and direct action results returned by
 * {@link ModelingTempSnapshotService}.</p>
 */
public final class ViewportTempSnapshotBarController implements AutoCloseable {

    /** Contribution identifier registered on the top canvas horizontal strip. */
    public static final String CONTRIBUTION_ID = "viewport-temp-snapshot-bar.strip";

    /** Rebindable default keyboard shortcuts for toggling temporary snapshot slots 1 through 4. */
    public static final List<String> DEFAULT_TOGGLE_SHORTCUTS =
            List.of("Ctrl+Alt+1", "Ctrl+Alt+2", "Ctrl+Alt+3", "Ctrl+Alt+4");

    /** Rebindable default keyboard shortcuts for saving temporary snapshot slots 1 through 4. */
    public static final List<String> DEFAULT_SAVE_SHORTCUTS =
            List.of("Ctrl+Alt+Shift+1", "Ctrl+Alt+Shift+2", "Ctrl+Alt+Shift+3", "Ctrl+Alt+Shift+4");

    /** Rebindable default keyboard shortcut for hiding the active temporary snapshot overlay. */
    public static final String DEFAULT_HIDE_SHORTCUT = "Ctrl+Alt+0";

    /** Rebindable default keyboard shortcut for manually refreshing temporary snapshot state. */
    public static final String DEFAULT_REFRESH_SHORTCUT = "Ctrl+Alt+R";

    private final PluginContext context;
    private final PluginLogger logger;
    private final UiHostCapabilityService uiHost;
    private final ViewportTempSnapshotBarViewBuilder viewBuilder;
    private final List<ResourceHandle> registrations = new ArrayList<>();

    private Registration activeContribution;
    private HorizontalStripView lastPublishedView;
    private boolean lastPublishedVisible;
    private boolean started;
    private boolean closed;

    /**
     * Creates a new controller bound to {@code context}.
     *
     * @param context plugin runtime context
     */
    public ViewportTempSnapshotBarController(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.uiHost =
                context.services().find(UiHostCapabilityService.class).orElse(UiHostCapabilityService.unavailable());
        this.viewBuilder = new ViewportTempSnapshotBarViewBuilder(context.localization());
    }

    /**
     * Registers global and widget actions, subscribes to lifecycle events, and performs an initial refresh.
     */
    public synchronized void start() {
        if (started || closed) {
            return;
        }
        if (!uiHost.isAvailable()) {
            logger.warn("viewport-temp-snapshot-bar: UiHostCapabilityService is unavailable; bar disabled");
            return;
        }
        started = true;

        registerActions();

        registerResource(
                "temp-snapshot lifecycle listener",
                context.eventBus()
                        .subscribe(
                                ModelingTempSnapshotLifecycleEvent.After.class,
                                EventThreadAffinity.UI,
                                this::onTempSnapshotAfter));
        registerResource(
                "project document lifecycle listener",
                context.eventBus()
                        .subscribe(
                                ProjectDocumentLifecycleEvent.After.class,
                                EventThreadAffinity.UI,
                                this::onProjectDocumentAfter));
        registerResource("uiHost ready listener", uiHost.onUiHostReady(this::refreshFromHost));

        refreshFromHost();
    }

    /**
     * Refreshes the temporary snapshot strip from the active modeling view.
     */
    public synchronized void refreshFromHost() {
        if (!started || closed) {
            return;
        }
        final ModelingTempSnapshotService service = activeServiceOrNull();
        if (service == null || !isServiceAvailable(service)) {
            hideStrip();
            return;
        }
        try {
            applyState(service.state());
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            hideStrip();
        }
    }

    /**
     * Requests Cubism Editor to capture the current modeling canvas into the given slot ({@code 0..3}).
     *
     * @param slotIndex zero-based slot index ({@code 0..3})
     */
    public synchronized void saveSlot(final int slotIndex) {
        if (!started || closed) {
            return;
        }
        if (!isValidSlotIndex(slotIndex)) {
            logger.warn("viewport-temp-snapshot-bar: ignoring save for invalid slot index " + slotIndex);
            return;
        }
        final ModelingTempSnapshotService service = activeServiceOrNull();
        if (service == null || !isServiceAvailable(service)) {
            hideStrip();
            return;
        }
        try {
            handleOperationResult(service.save(slotIndex));
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            hideStrip();
        }
    }

    /**
     * Toggles display of the saved temporary snapshot in the given slot ({@code 0..3}).
     *
     * @param slotIndex zero-based slot index ({@code 0..3})
     */
    public synchronized void toggleSlot(final int slotIndex) {
        if (!started || closed) {
            return;
        }
        if (!isValidSlotIndex(slotIndex)) {
            logger.warn("viewport-temp-snapshot-bar: ignoring toggle for invalid slot index " + slotIndex);
            return;
        }
        final ModelingTempSnapshotService service = activeServiceOrNull();
        if (service == null || !isServiceAvailable(service)) {
            hideStrip();
            return;
        }
        try {
            handleOperationResult(service.toggle(slotIndex));
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            hideStrip();
        }
    }

    /**
     * Hides whichever temporary snapshot slot is currently visible.
     */
    public synchronized void hideSnapshot() {
        if (!started || closed) {
            return;
        }
        final ModelingTempSnapshotService service = activeServiceOrNull();
        if (service == null || !isServiceAvailable(service)) {
            hideStrip();
            return;
        }
        try {
            handleOperationResult(service.hide());
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            hideStrip();
        }
    }

    private void registerActions() {
        for (int slotIndex = 0; slotIndex < ModelingTempSnapshotService.SLOT_COUNT; slotIndex++) {
            final int slot = slotIndex;
            final int displayNumber = slotIndex + 1;
            final String toggleActionId = ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_TOGGLE.get(slotIndex);
            registerResource(
                    "action " + toggleActionId,
                    context.actions()
                            .register(
                                    toggleActionId,
                                    ActionRegistry.Action.of(
                                            toggleActionId,
                                            localizedFormat(
                                                    "tempsnapshot.action.slotToggle",
                                                    "Toggle Temporary Snapshot Slot {0}",
                                                    displayNumber),
                                            DEFAULT_TOGGLE_SHORTCUTS.get(slotIndex),
                                            actionContext -> toggleSlot(slot))));

            final String saveActionId = ViewportTempSnapshotBarViewBuilder.ACTION_SLOT_SAVE.get(slotIndex);
            registerResource(
                    "action " + saveActionId,
                    context.actions()
                            .register(
                                    saveActionId,
                                    ActionRegistry.Action.of(
                                            saveActionId,
                                            localizedFormat(
                                                    "tempsnapshot.action.slotSave",
                                                    "Save Temporary Snapshot Slot {0}",
                                                    displayNumber),
                                            DEFAULT_SAVE_SHORTCUTS.get(slotIndex),
                                            actionContext -> saveSlot(slot))));
        }

        registerResource(
                "action " + ViewportTempSnapshotBarViewBuilder.ACTION_HIDE,
                context.actions()
                        .register(
                                ViewportTempSnapshotBarViewBuilder.ACTION_HIDE,
                                ActionRegistry.Action.of(
                                        ViewportTempSnapshotBarViewBuilder.ACTION_HIDE,
                                        localizedText("tempsnapshot.action.hide", "Hide Temporary Snapshot"),
                                        DEFAULT_HIDE_SHORTCUT,
                                        actionContext -> hideSnapshot())));
        registerResource(
                "action " + ViewportTempSnapshotBarViewBuilder.ACTION_REFRESH,
                context.actions()
                        .register(
                                ViewportTempSnapshotBarViewBuilder.ACTION_REFRESH,
                                ActionRegistry.Action.of(
                                        ViewportTempSnapshotBarViewBuilder.ACTION_REFRESH,
                                        localizedText(
                                                "tempsnapshot.action.refresh", "Refresh Temporary Snapshot State"),
                                        DEFAULT_REFRESH_SHORTCUT,
                                        actionContext -> refreshFromHost())));
        registerResource(
                "action " + ViewportTempSnapshotBarViewBuilder.ACTION_MENU,
                context.actions()
                        .register(
                                ViewportTempSnapshotBarViewBuilder.ACTION_MENU,
                                ActionRegistry.Action.internalWidget(
                                        ViewportTempSnapshotBarViewBuilder.ACTION_MENU,
                                        localizedText("tempsnapshot.action.menu", "Temporary Snapshot Menu"),
                                        this::handleMenuAction)));
    }

    private void handleMenuAction(final ActionRegistry.ActionContext actionContext) {
        final Optional<UiActionEvent> uiEvent = actionContext.uiEvent();
        if (uiEvent.isEmpty() || !(uiEvent.get().value() instanceof UiActionEvent.SelectionValue selectionValue)) {
            return;
        }
        final String selected = selectionValue.value();
        if (ViewportTempSnapshotBarViewBuilder.MENU_VALUE_REFRESH.equals(selected)) {
            refreshFromHost();
            return;
        }
        if (selected.startsWith(ViewportTempSnapshotBarViewBuilder.MENU_VALUE_SAVE_PREFIX)) {
            final String suffix =
                    selected.substring(ViewportTempSnapshotBarViewBuilder.MENU_VALUE_SAVE_PREFIX.length());
            final int slotIndex = parseSlotIndex(suffix);
            if (isValidSlotIndex(slotIndex)) {
                saveSlot(slotIndex);
            }
        }
    }

    private void onTempSnapshotAfter(final ModelingTempSnapshotLifecycleEvent.After event) {
        synchronized (this) {
            if (!started || closed || event == null) {
                return;
            }
        }
        refreshFromHost();
    }

    private void onProjectDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        synchronized (this) {
            if (!started || closed || event == null) {
                return;
            }
            if (event.operation() == ProjectDocumentLifecycleEvent.Operation.CLOSE) {
                hideStrip();
                return;
            }
        }
        refreshFromHost();
    }

    private void handleOperationResult(final TempSnapshotOperationResult result) {
        if (result == null) {
            hideStrip();
            return;
        }
        final TempSnapshotOperationStatus status = result.status();
        switch (status) {
            case APPLIED, NO_OP -> applyState(result.state());
            case SLOT_EMPTY -> {
                logger.debug("viewport-temp-snapshot-bar: slot " + result.slotIndex() + " is empty");
                applyState(result.state());
            }
            case NOT_MODELING_VIEW, UNAVAILABLE -> hideStrip();
            case INVALID_SLOT -> {
                logger.warn("viewport-temp-snapshot-bar: invalid slot index " + result.slotIndex() + ": "
                        + result.detail());
                applyState(result.state());
            }
        }
    }

    private void applyState(final TempSnapshotState state) {
        if (state == null || !state.available() || !state.modelingViewActive()) {
            hideStrip();
            return;
        }
        publish(viewBuilder.build(state), true);
    }

    private void hideStrip() {
        publish(ViewportTempSnapshotBarViewBuilder.emptyView(), false);
    }

    private ModelingTempSnapshotService activeServiceOrNull() {
        try {
            final CubismFacade cubism = context.cubism();
            return cubism != null ? cubism.tempSnapshots() : null;
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            return null;
        }
    }

    private boolean isServiceAvailable(final ModelingTempSnapshotService service) {
        try {
            return service.isAvailable();
        } catch (IllegalStateException | UnsupportedOperationException ignored) {
            return false;
        }
    }

    private static boolean isValidSlotIndex(final int slotIndex) {
        return slotIndex >= 0 && slotIndex < ModelingTempSnapshotService.SLOT_COUNT;
    }

    private static int parseSlotIndex(final String text) {
        if (text == null || text.length() != 1) {
            return -1;
        }
        final char ch = text.charAt(0);
        if (ch < '0' || ch > '9') {
            return -1;
        }
        return ch - '0';
    }

    private String localizedText(final String key, final String fallback) {
        final PluginLocalization loc = context.localization();
        if (loc != null && loc.isAvailable() && loc.contains(key)) {
            final String resolved = loc.text(key, fallback);
            if (resolved != null && !resolved.isBlank()) {
                return resolved;
            }
        }
        return fallback;
    }

    private String localizedFormat(final String key, final String fallbackPattern, final Object... args) {
        final PluginLocalization loc = context.localization();
        if (loc != null && loc.isAvailable() && loc.contains(key)) {
            final String formatted = loc.format(key, args);
            if (formatted != null && !formatted.isBlank()) {
                return formatted;
            }
        }
        String result = fallbackPattern;
        for (int i = 0; i < args.length; i++) {
            result = result.replace("{" + i + "}", String.valueOf(args[i]));
        }
        return result;
    }

    private void registerResource(final String label, final Registration registration) {
        if (registration != null) {
            registrations.add(new ResourceHandle(label, registration));
        }
    }

    private void publish(final HorizontalStripView view, final boolean visible) {
        if (activeContribution != null && visible == lastPublishedVisible && Objects.equals(view, lastPublishedView)) {
            return;
        }
        final Registration previous = activeContribution;
        activeContribution = null;
        if (previous != null) {
            try {
                previous.close();
            } catch (Exception e) {
                logger.error("viewport-temp-snapshot-bar: failed to close previous horizontal panel contribution", e);
            }
        }
        final HorizontalPanelContribution contribution = new HorizontalPanelContribution(
                CONTRIBUTION_ID, view, HorizontalToolbarContribution.HorizontalSide.TOP, visible);
        activeContribution = uiHost.contributeHorizontalPanel(contribution);
        lastPublishedView = view;
        lastPublishedVisible = visible;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        started = false;
        final Registration previous = activeContribution;
        activeContribution = null;
        lastPublishedView = null;
        lastPublishedVisible = false;

        final List<ResourceHandle> toClose = new ArrayList<>(registrations);
        registrations.clear();

        Exception aggregated = null;
        final List<String> failedResources = new ArrayList<>();

        if (previous != null) {
            try {
                previous.close();
            } catch (Exception e) {
                aggregated = e;
                failedResources.add("horizontal panel contribution");
            }
        }

        for (int i = toClose.size() - 1; i >= 0; i--) {
            final ResourceHandle handle = toClose.get(i);
            try {
                handle.registration().close();
            } catch (Exception e) {
                if (aggregated == null) {
                    aggregated = e;
                } else if (aggregated != e) {
                    aggregated.addSuppressed(e);
                }
                failedResources.add(handle.label());
            }
        }

        if (aggregated != null) {
            logger.error(
                    "viewport-temp-snapshot-bar: failed to dispose " + failedResources.size()
                            + " registration(s) during controller close (" + String.join(", ", failedResources) + ")",
                    aggregated);
        }
    }

    private record ResourceHandle(String label, Registration registration) {}
}

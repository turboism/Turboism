package dev.turboism.plugin.paletteflyout;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.ui.PaletteFlyoutRequest;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.VerticalToolbarContribution;
import java.awt.AWTEvent;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerEvent;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;

/**
 * Adds Photoshop-style vertical-strip flyout toggles for native Cubism palettes and custom tabs.
 *
 * <p>Clicking any icon borrows the live palette component into the shared vertical-toolbar flyout
 * so native tabs, filter boxes, and custom embedded panels stay synchronized in real time.</p>
 */
public final class PaletteFlyoutPlugin implements TurboismPlugin {

    static final String TOOLBAR_ID = "palette.flyout.toolstrip";
    static final String GROUP_TOOLBAR_ID_PREFIX = "palette.flyout.group.";
    static final String ACTION_ID_PREFIX = "palette.flyout.toggle.";
    static final String ACTION_FORMAT_KEY = "palette.flyout.action.format";
    private static final long MOUNT_WATCH_MASK = AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK;
    private static final String MOUNT_FAILURE = "Cannot mount sidebar: ";
    private static final String MOUNT_WATCH_STARTED = "Waiting for canvas and right-dock container attachment";
    private final AtomicBoolean mountCheckQueued = new AtomicBoolean();
    private AWTEventListener mountWatchListener;
    private boolean mountPending;

    private final AtomicBoolean enabled = new AtomicBoolean();
    private final List<Registration> actionRegistrations = new ArrayList<>();
    private final List<Registration> toolbarRegistrations = new ArrayList<>();
    private final Map<String, OpenFlyout> openFlyouts = new LinkedHashMap<>();
    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization localization;
    private UiHostCapabilityService uiHost;
    private PaletteFlyoutSettings settings;
    private List<PaletteTabInfo> discoveredTabs = List.of();
    private Map<Integer, List<PaletteTabInfo>> contributedGroups = Map.of();

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.localization = context.localization();
        this.settings = new PaletteFlyoutSettings(context, this::onVisibilityChanged, this::onViewOptionsChanged);
        logger.info("PaletteFlyoutPlugin initialized");
    }

    @Override
    public synchronized void enable() {
        if (enabled.get()) {
            return;
        }
        uiHost = context.services().require(UiHostCapabilityService.class);
        settings.enable();
        enabled.set(true);
        syncTabs();
        logger.info("PaletteFlyoutPlugin enabled");
    }

    @Override
    public synchronized void disable() {
        if (!enabled.compareAndSet(true, false)) {
            return;
        }
        stopMountWatch();
        closeAllFlyouts();
        clearToolbarContributions();
        settings.disable();
        discoveredTabs = List.of();
        contributedGroups = Map.of();
        logger.info("PaletteFlyoutPlugin disabled");
    }

    @Override
    public void shutdown() {
        disable();
        logger.info("PaletteFlyoutPlugin shutdown");
    }

    /** Reconciles the vertical toolbar buttons against the currently docked workspace tabs. */
    synchronized void syncTabs() {
        if (!enabled.get() || uiHost == null) {
            return;
        }
        final List<PaletteTabInfo> discovered;
        try {
            discovered = PaletteIconCatalog.sortTabs(List.copyOf(uiHost.listPaletteTabs()));
        } catch (RuntimeException failure) {
            logger.warn("PaletteFlyoutPlugin tab discovery failed safely: " + failure.getMessage());
            return;
        }
        discoveredTabs = discovered;
        settings.syncTabControls(uiHost, discoveredTabs, localization);
        rebuildToolbarForVisibleTabs();
    }

    private synchronized void onVisibilityChanged() {
        if (!enabled.get() || uiHost == null) {
            return;
        }
        settings.syncTabControls(uiHost, discoveredTabs, localization);
        final Map<Integer, List<PaletteTabInfo>> nextGroups = settings.groupVisibleTabs(discoveredTabs);
        if (!nextGroups.equals(contributedGroups)) {
            closeAllFlyouts();
        }
        rebuildToolbarForVisibleTabs();
    }

    private void rebuildToolbarForVisibleTabs() {
        final Map<Integer, List<PaletteTabInfo>> grouped = settings.groupVisibleTabs(discoveredTabs);
        if (grouped.isEmpty()) {
            stopMountWatch();
        }
        if (grouped.equals(contributedGroups)) {
            return;
        }
        final List<Registration> previousToolbars = new ArrayList<>(toolbarRegistrations);
        toolbarRegistrations.clear();
        clearActionRegistrations();
        contributedGroups = grouped;
        if (grouped.isEmpty()) {
            closeRegistrations(previousToolbars);
            return;
        }
        int totalButtons = 0;
        try {
            for (final Map.Entry<Integer, List<PaletteTabInfo>> groupEntry : grouped.entrySet()) {
                final String toolbarId = toolbarIdForGroup(groupEntry.getKey());
                final List<PaletteTabInfo> members = groupEntry.getValue();
                final List<VerticalToolbarContribution.ToolButton> buttons = new ArrayList<>(members.size());
                for (final PaletteTabInfo tab : members) {
                    final String buttonId = PaletteIconCatalog.buttonIdFor(tab.paletteId());
                    final String actionId = ACTION_ID_PREFIX + buttonId;
                    final String actionLabel = localization.format(ACTION_FORMAT_KEY, tab.title());
                    final String tooltip = tab.title();
                    final String iconPath = PaletteIconCatalog.iconPathFor(tab);
                    actionRegistrations.add(context.actions()
                            .register(
                                    actionId,
                                    ActionRegistry.Action.of(
                                            actionId,
                                            actionLabel,
                                            null,
                                            ignored -> togglePalette(tab.paletteId(), toolbarId, buttonId))));
                    buttons.add(new VerticalToolbarContribution.ToolButton(buttonId, iconPath, tooltip, actionId));
                }
                toolbarRegistrations.add(uiHost.contributeVerticalToolbar(new VerticalToolbarContribution(
                        toolbarId, buttons, VerticalToolbarContribution.VerticalSide.RIGHT)));
                totalButtons += buttons.size();
            }
            // Remove old strips only after new strips are mounted so the shared right dock never empties and collapses.
            closeRegistrations(previousToolbars);
            logger.info("PaletteFlyoutPlugin synchronized " + totalButtons + " palette flyout buttons across "
                    + grouped.size() + " group(s)");
        } catch (RuntimeException failure) {
            closeRegistrations(previousToolbars);
            clearToolbarContributions();
            contributedGroups = Map.of();
            if (!mountPending) {
                logger.warn(MOUNT_FAILURE + failure.getMessage());
                startMountWatch();
            }
            return;
        }
        stopMountWatch();
    }

    /** Cubism can create the canvas and right-dock container after the last startup event. */
    private void startMountWatch() {
        mountPending = true;
        if (mountWatchListener != null) {
            return;
        }
        final AWTEventListener listener = this::onMountAwtEvent;
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(listener, MOUNT_WATCH_MASK);
            mountWatchListener = listener;
            logger.info(MOUNT_WATCH_STARTED);
        } catch (HeadlessException | SecurityException ignored) {
            // Headless environments rely on direct syncTabs() and lifecycle event callbacks.
        }
    }

    private void onMountAwtEvent(final AWTEvent event) {
        if (!mountPending || !enabled.get()) {
            return;
        }
        final int id = event.getID();
        if (id != ContainerEvent.COMPONENT_ADDED
                && id != WindowEvent.WINDOW_OPENED
                && id != WindowEvent.WINDOW_ACTIVATED) {
            return;
        }
        if (mountCheckQueued.compareAndSet(false, true)) {
            SwingUtilities.invokeLater(() -> {
                mountCheckQueued.set(false);
                if (enabled.get() && mountPending) {
                    syncTabs();
                }
            });
        }
    }

    private void stopMountWatch() {
        mountPending = false;
        mountCheckQueued.set(false);
        final AWTEventListener listener = mountWatchListener;
        mountWatchListener = null;
        if (listener != null) {
            try {
                Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
            } catch (HeadlessException | SecurityException ignored) {
                // Toolkit unavailable in headless environments.
            }
        }
    }

    static String toolbarIdForGroup(final int groupNumber) {
        return GROUP_TOOLBAR_ID_PREFIX + groupNumber;
    }

    private synchronized void togglePalette(final String paletteId, final String toolbarId, final String buttonId) {
        if (!enabled.get() || uiHost == null) {
            return;
        }
        final OpenFlyout existing = openFlyouts.remove(paletteId);
        if (existing != null) {
            closeFlyoutRegistration(existing.registration());
            return;
        }
        final PaletteFlyoutRequest request = buildFlyoutRequest(paletteId, toolbarId, buttonId);
        openFlyout(request);
    }

    private PaletteFlyoutRequest buildFlyoutRequest(
            final String paletteId, final String toolbarId, final String buttonId) {
        return new PaletteFlyoutRequest(
                paletteId,
                toolbarId,
                buttonId,
                settings.isScrollSyncEnabled(),
                settings.isSelectionSyncEnabled(),
                settings.isFilterSyncEnabled(),
                settings.isExpandSyncEnabled());
    }

    private void openFlyout(final PaletteFlyoutRequest request) {
        try {
            final Registration opened = uiHost.openPaletteFlyout(request);
            if (opened != null) {
                openFlyouts.put(request.paletteId(), new OpenFlyout(request, opened));
            }
        } catch (RuntimeException failure) {
            logger.warn("PaletteFlyoutPlugin failed to open flyout for " + request.paletteId() + ": "
                    + failure.getMessage());
        }
    }

    private synchronized void onViewOptionsChanged() {
        if (!enabled.get() || uiHost == null || openFlyouts.isEmpty()) {
            return;
        }
        final List<OpenFlyout> previous = new ArrayList<>(openFlyouts.values());
        openFlyouts.clear();
        for (final OpenFlyout open : previous) {
            closeFlyoutRegistration(open.registration());
        }
        for (final OpenFlyout open : previous) {
            final PaletteFlyoutRequest prior = open.request();
            openFlyout(buildFlyoutRequest(prior.paletteId(), prior.toolbarId(), prior.buttonId()));
        }
    }

    /**
     * Reconciles sidebar buttons when another plugin loads or unloads custom panels.
     *
     * @param event plugin lifecycle event
     */
    @SubscribeEvent
    public void onPluginLifecycle(final PluginLifecycleEvent event) {
        if (event != null
                && event.outcome() == PluginLifecycleEvent.Outcome.SUCCEEDED
                && (event.phase() == PluginLifecycleEvent.Phase.LOAD
                        || event.phase() == PluginLifecycleEvent.Phase.UNLOAD)) {
            syncTabs();
        }
    }

    /**
     * Reconciles sidebar buttons once Cubism Editor finishes initializing native palettes.
     *
     * @param event editor startup completion event
     */
    @SubscribeEvent
    public void onEditorStartup(final EditorStartupEvent.After event) {
        if (event != null) {
            syncTabs();
        }
    }

    /**
     * Reconciles sidebar buttons when a document opens or becomes active.
     *
     * @param event settled project document lifecycle event
     */
    @SubscribeEvent
    public void onDocumentLifecycle(final ProjectDocumentLifecycleEvent.After event) {
        if (event != null
                && event.succeeded()
                && (event.operation() == ProjectDocumentLifecycleEvent.Operation.OPEN
                        || event.operation() == ProjectDocumentLifecycleEvent.Operation.CREATE
                        || event.operation() == ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE)) {
            syncTabs();
        }
    }

    private void closeAllFlyouts() {
        final List<OpenFlyout> flyouts = new ArrayList<>(openFlyouts.values());
        openFlyouts.clear();
        for (final OpenFlyout flyout : flyouts) {
            closeFlyoutRegistration(flyout.registration());
        }
    }

    private void closeFlyoutRegistration(final Registration registration) {
        if (registration == null) {
            return;
        }
        try {
            registration.close();
        } catch (RuntimeException failure) {
            logger.warn("PaletteFlyoutPlugin flyout close failed safely: " + failure.getMessage());
        }
    }

    private void clearToolbarContributions() {
        final List<Registration> existing = new ArrayList<>(toolbarRegistrations);
        toolbarRegistrations.clear();
        closeRegistrations(existing);
        clearActionRegistrations();
    }

    private void clearActionRegistrations() {
        for (int index = actionRegistrations.size() - 1; index >= 0; index--) {
            try {
                actionRegistrations.get(index).close();
            } catch (RuntimeException ignored) {
                // Best-effort action cleanup.
            }
        }
        actionRegistrations.clear();
    }

    private void closeRegistrations(final List<Registration> registrations) {
        for (int index = registrations.size() - 1; index >= 0; index--) {
            try {
                registrations.get(index).close();
            } catch (RuntimeException failure) {
                logger.warn("PaletteFlyoutPlugin toolbar close failed safely: " + failure.getMessage());
            }
        }
    }

    private record OpenFlyout(PaletteFlyoutRequest request, Registration registration) {}
}

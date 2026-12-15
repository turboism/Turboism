package dev.turboism.plugin.paletteflyout;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.PaletteFlyoutRequest;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.VerticalToolbarContribution;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Adds Photoshop-style vertical-strip flyout toggles for native Cubism palettes and custom tabs.
 *
 * <p>Clicking any icon borrows the live palette component into the shared vertical-toolbar flyout
 * so native tabs, filter boxes, and custom embedded panels stay synchronized in real time.</p>
 */
public final class PaletteFlyoutPlugin implements TurboismPlugin {

    static final String TOOLBAR_ID = "palette.flyout.toolstrip";
    static final String ACTION_ID_PREFIX = "palette.flyout.toggle.";
    static final String ACTION_FORMAT_KEY = "palette.flyout.action.format";
    private static final String SYNC_TASK_ID = "palette-flyout-sync";
    private static final Duration SYNC_DELAY = Duration.ofSeconds(2);

    private final AtomicBoolean enabled = new AtomicBoolean();
    private final List<Registration> actionRegistrations = new ArrayList<>();
    private final Map<String, Registration> openFlyouts = new LinkedHashMap<>();
    private PluginContext context;
    private PluginLogger logger;
    private PluginLocalization localization;
    private UiHostCapabilityService uiHost;
    private PaletteFlyoutSettings settings;
    private TaskHandle syncTask;
    private Registration toolbarRegistration;
    private List<PaletteTabInfo> discoveredTabs = List.of();
    private List<PaletteTabInfo> contributedTabs = List.of();

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.localization = context.localization();
        this.settings = new PaletteFlyoutSettings(context, this::onVisibilityChanged);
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
        scheduleSync();
        logger.info("PaletteFlyoutPlugin enabled");
    }

    @Override
    public synchronized void disable() {
        if (!enabled.compareAndSet(true, false)) {
            return;
        }
        cancelSyncTask();
        closeAllFlyouts();
        clearToolbarContributions();
        settings.disable();
        discoveredTabs = List.of();
        contributedTabs = List.of();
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
        if (!discovered.equals(discoveredTabs)) {
            discoveredTabs = discovered;
            settings.syncTabControls(uiHost, discoveredTabs, localization);
        }
        rebuildToolbarForVisibleTabs();
    }

    private synchronized void onVisibilityChanged() {
        if (!enabled.get() || uiHost == null) {
            return;
        }
        final List<String> hiddenOpenIds = new ArrayList<>();
        for (final String openId : openFlyouts.keySet()) {
            if (!settings.isVisible(openId)) {
                hiddenOpenIds.add(openId);
            }
        }
        for (final String hiddenId : hiddenOpenIds) {
            closeFlyoutRegistration(openFlyouts.remove(hiddenId));
        }
        rebuildToolbarForVisibleTabs();
    }

    private void rebuildToolbarForVisibleTabs() {
        final List<PaletteTabInfo> visible = new ArrayList<>(discoveredTabs.size());
        for (final PaletteTabInfo tab : discoveredTabs) {
            if (settings.isVisible(tab.paletteId())) {
                visible.add(tab);
            }
        }
        if (visible.equals(contributedTabs)) {
            return;
        }
        clearToolbarContributions();
        contributedTabs = List.copyOf(visible);
        if (visible.isEmpty()) {
            return;
        }
        final List<VerticalToolbarContribution.ToolButton> buttons = new ArrayList<>(visible.size());
        try {
            for (final PaletteTabInfo tab : visible) {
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
                                        ignored -> togglePalette(tab.paletteId(), buttonId))));
                buttons.add(new VerticalToolbarContribution.ToolButton(buttonId, iconPath, tooltip, actionId));
            }
            toolbarRegistration = uiHost.contributeVerticalToolbar(new VerticalToolbarContribution(
                    TOOLBAR_ID, buttons, VerticalToolbarContribution.VerticalSide.RIGHT));
            logger.info("PaletteFlyoutPlugin synchronized " + buttons.size() + " palette flyout buttons");
        } catch (RuntimeException failure) {
            clearToolbarContributions();
            contributedTabs = List.of();
            logger.warn("PaletteFlyoutPlugin toolbar contribution failed safely: " + failure.getMessage());
        }
    }

    private synchronized void togglePalette(final String paletteId, final String buttonId) {
        if (!enabled.get() || uiHost == null) {
            return;
        }
        final Registration existing = openFlyouts.remove(paletteId);
        if (existing != null) {
            closeFlyoutRegistration(existing);
            return;
        }
        try {
            final Registration opened =
                    uiHost.openPaletteFlyout(new PaletteFlyoutRequest(paletteId, TOOLBAR_ID, buttonId));
            if (opened != null) {
                openFlyouts.put(paletteId, opened);
            }
        } catch (RuntimeException failure) {
            logger.warn("PaletteFlyoutPlugin failed to open flyout for " + paletteId + ": " + failure.getMessage());
        }
    }

    private void scheduleSync() {
        final PluginTaskScheduler scheduler = context.tasks();
        if (scheduler == null || !scheduler.isAvailable()) {
            return;
        }
        try {
            final TaskSubmission submission = scheduler.scheduleWithFixedDelay(new FixedDelayTaskRequest(
                    new TaskId(SYNC_TASK_ID),
                    PluginTaskKind.LOW_FREQUENCY_REFRESH,
                    PluginTaskPriority.LOW,
                    SYNC_DELAY,
                    SYNC_DELAY,
                    ignored -> {
                        if (enabled.get()) {
                            syncTabs();
                        }
                    }));
            if (submission.accepted()) {
                syncTask = submission.handle();
            } else {
                logger.warn("PaletteFlyoutPlugin sync task not accepted: "
                        + submission.rejectionReason().map(Object::toString).orElse("unknown"));
            }
        } catch (RuntimeException failure) {
            logger.warn("PaletteFlyoutPlugin sync task rejected: " + failure.getMessage());
        }
    }

    private void cancelSyncTask() {
        final TaskHandle handle = syncTask;
        syncTask = null;
        if (handle != null) {
            try {
                handle.close();
            } catch (RuntimeException ignored) {
                // Best-effort cleanup during disable/shutdown.
            }
        }
    }

    private void closeAllFlyouts() {
        final List<Registration> registrations = new ArrayList<>(openFlyouts.values());
        openFlyouts.clear();
        for (final Registration registration : registrations) {
            closeFlyoutRegistration(registration);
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
        final Registration toolbar = toolbarRegistration;
        toolbarRegistration = null;
        if (toolbar != null) {
            try {
                toolbar.close();
            } catch (RuntimeException failure) {
                logger.warn("PaletteFlyoutPlugin toolbar close failed safely: " + failure.getMessage());
            }
        }
        for (int index = actionRegistrations.size() - 1; index >= 0; index--) {
            try {
                actionRegistrations.get(index).close();
            } catch (RuntimeException ignored) {
                // Best-effort action cleanup.
            }
        }
        actionRegistrations.clear();
    }
}

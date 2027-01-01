package dev.turboism.plugin.shapepasteworkbench;

import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteCapabilities;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteErrorFormatter;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteModelSnapshot;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePastePreset;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePastePresetStore;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteSessionManager;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteSessionManager.ActiveSession;
import dev.turboism.plugin.shapepasteworkbench.ui.ShapePasteWorkbenchDialog;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyPasteResult;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.Status;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.WindowConstants;

/**
 * First-party standalone non-modal Shape Paste Workbench plugin.
 *
 * <p>Consumes {@link ShapeCopyPasteService} via {@link CubismFacade#shapeCopyPaste()} to deliver
 * selective 11-attribute filtering, horizontal/vertical mirrored shape paste, blend weight mixing,
 * host paste-blend settings synchronization, and persistent custom presets across all 21 reviewed
 * Cubism Editor versions ({@code 5.0.00}–{@code 5.3.05}). Purely event-driven with zero timers or
 * polling loops.</p>
 */
public final class ShapePasteWorkbenchPlugin implements TurboismPlugin {

    /** Action ID opening the non-modal Shape Paste Workbench dialog. */
    public static final String OPEN_WORKBENCH_ACTION_ID = "dev.turboism.plugin.shape-paste-workbench.open-workbench";
    /** Action ID capturing the current selection into a headless shape copy session. */
    public static final String CAPTURE_SELECTION_ACTION_ID =
            "dev.turboism.plugin.shape-paste-workbench.capture-selection";
    /** Action ID applying the last-used preset onto the current selection. */
    public static final String APPLY_LAST_PRESET_ACTION_ID =
            "dev.turboism.plugin.shape-paste-workbench.apply-last-preset";
    /** Action ID applying horizontal mirror positions-only paste onto the current selection. */
    public static final String APPLY_MIRROR_POSITIONS_ACTION_ID =
            "dev.turboism.plugin.shape-paste-workbench.apply-mirror-positions";

    private static final int MENU_ORDER_OPEN = 160;
    private static final int MENU_ORDER_CAPTURE = 161;
    private static final int MENU_ORDER_APPLY_LAST = 162;
    private static final int MENU_ORDER_APPLY_MIRROR = 163;

    private static final String NOTICE_ESCAPE_ACTION_KEY = "closeShapePasteNoticeDialog";
    private static final Duration TEARDOWN_TIMEOUT = Duration.ofSeconds(2);

    private final Object windowLock = new Object();
    private final AtomicLong generation = new AtomicLong();
    private final AtomicInteger selfMutationDepth = new AtomicInteger();
    private final ShapePasteSessionManager sessionManager = new ShapePasteSessionManager();
    private final ShapePastePresetStore presetStore = new ShapePastePresetStore();
    private final List<Registration> registrations = new ArrayList<>();

    private PluginContext context;
    private UiScheduler cachedUiScheduler;
    private ShapePasteWorkbenchDialog activeDialog;

    /** Creates the Shape Paste Workbench plugin instance. */
    public ShapePasteWorkbenchPlugin() {}

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.cachedUiScheduler = resolveUiScheduler().orElse(null);
    }

    @Override
    public void enable() {
        if (context == null) {
            throw new IllegalStateException("Shape Paste Workbench must be initialized before enable.");
        }
        disable();
        presetStore.load(resolvePluginStorage());
        final long currentGen = generation.incrementAndGet();
        registerActionsAndMenus(currentGen);
    }

    /**
     * Releases any active copy session on document switch/close and marks the workbench stale so
     * capabilities and selectable objects refresh cleanly.
     *
     * @param event project document lifecycle after event
     */
    @SubscribeEvent
    public void onProjectDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        final ShapeCopyPasteService service = resolveShapeCopyPasteService().orElse(null);
        sessionManager.releaseActiveSession(service);
        notifyDialogOfExternalChange(true);
    }

    /**
     * Marks the active session and open workbench stale when Undo/Redo or history transactions
     * settle outside the workbench's own mutation fence.
     *
     * @param event history lifecycle after event
     */
    @SubscribeEvent
    public void onHistoryAfter(final HistoryLifecycleEvent.After event) {
        if (selfMutationDepth.get() > 0) {
            return;
        }
        sessionManager.markStale();
        notifyDialogOfExternalChange(false);
    }

    /**
     * Marks the active session and open workbench stale when model objects are created, deleted,
     * renamed, or reparented.
     *
     * @param event model object lifecycle after event
     */
    @SubscribeEvent
    public void onModelObjectAfter(final ModelObjectLifecycleEvent.After event) {
        if (selfMutationDepth.get() > 0) {
            return;
        }
        sessionManager.markStale();
        notifyDialogOfExternalChange(false);
    }

    /**
     * Marks the open workbench stale when an external shape copy/paste operation or blend-settings
     * update completes.
     *
     * @param event shape copy/paste lifecycle after event
     */
    @SubscribeEvent
    public void onShapeCopyPasteAfter(final ShapeCopyPasteLifecycleEvent.After event) {
        if (selfMutationDepth.get() > 0) {
            return;
        }
        notifyDialogOfExternalChange(false);
    }

    @Override
    public void disable() {
        final ShapePasteWorkbenchDialog dialogToDispose;
        final List<Registration> toClose;
        synchronized (windowLock) {
            generation.incrementAndGet();
            dialogToDispose = activeDialog;
            activeDialog = null;
            toClose = List.copyOf(registrations);
            registrations.clear();
        }
        for (final Registration reg : toClose) {
            try {
                reg.close();
            } catch (final RuntimeException ignored) {
                // Best-effort registration cleanup.
            }
        }
        sessionManager.releaseActiveSession(resolveShapeCopyPasteService().orElse(null));
        if (dialogToDispose != null) {
            final UiScheduler scheduler = cachedUiScheduler;
            if (scheduler != null) {
                scheduler.runUiTeardown(dialogToDispose::dispose, TEARDOWN_TIMEOUT);
            } else {
                dialogToDispose.dispose();
            }
        }
    }

    @Override
    public void shutdown() {
        disable();
        context = null;
    }

    /** Returns the currently active dialog instance (for lifecycle tests). */
    ShapePasteWorkbenchDialog activeDialogForTest() {
        synchronized (windowLock) {
            return activeDialog;
        }
    }

    /** Returns the session manager (for lifecycle tests). */
    ShapePasteSessionManager sessionManagerForTest() {
        return sessionManager;
    }

    /** Returns the preset store (for lifecycle tests). */
    ShapePastePresetStore presetStoreForTest() {
        return presetStore;
    }

    private void registerActionsAndMenus(final long enabledGeneration) {
        final Optional<ActionRegistry> actionsOpt = resolveActionRegistry();
        final Optional<MenuRegistry> menusOpt = resolveMenuRegistry();
        final Optional<UiScheduler> schedulerOpt =
                cachedUiScheduler != null ? Optional.of(cachedUiScheduler) : resolveUiScheduler();
        if (actionsOpt.isEmpty() || schedulerOpt.isEmpty()) {
            return;
        }
        final ActionRegistry actions = actionsOpt.get();
        final UiScheduler scheduler = schedulerOpt.get();
        cachedUiScheduler = scheduler;

        final List<Registration> created = new ArrayList<>();
        final String openLabel = text("action.openWorkbench.label");
        final String captureLabel = text("action.captureSelection.label");
        final String applyLastLabel = text("action.applyLastPreset.label");
        final String applyMirrorLabel = text("action.applyMirrorPositions.label");

        created.add(registerAction(
                actions,
                OPEN_WORKBENCH_ACTION_ID,
                openLabel,
                () -> scheduler.runOnUiThread(() -> openWorkbench(enabledGeneration))));
        created.add(registerAction(
                actions,
                CAPTURE_SELECTION_ACTION_ID,
                captureLabel,
                () -> scheduler.runOnUiThread(() -> triggerQuickCapture(enabledGeneration))));
        created.add(registerAction(
                actions,
                APPLY_LAST_PRESET_ACTION_ID,
                applyLastLabel,
                () -> scheduler.runOnUiThread(() -> triggerQuickApplyPreset(enabledGeneration, false))));
        created.add(registerAction(
                actions,
                APPLY_MIRROR_POSITIONS_ACTION_ID,
                applyMirrorLabel,
                () -> scheduler.runOnUiThread(() -> triggerQuickApplyPreset(enabledGeneration, true))));

        if (menusOpt.isPresent()) {
            final MenuRegistry menus = menusOpt.get();
            final String group = text("menu.turboism.group");
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + openLabel, OPEN_WORKBENCH_ACTION_ID, MENU_ORDER_OPEN)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + group + "/" + captureLabel, CAPTURE_SELECTION_ACTION_ID, MENU_ORDER_CAPTURE)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + group + "/" + applyLastLabel, APPLY_LAST_PRESET_ACTION_ID, MENU_ORDER_APPLY_LAST)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + group + "/" + applyMirrorLabel,
                    APPLY_MIRROR_POSITIONS_ACTION_ID,
                    MENU_ORDER_APPLY_MIRROR)));
        }

        synchronized (windowLock) {
            if (generation.get() != enabledGeneration) {
                for (final Registration reg : created) {
                    reg.close();
                }
                return;
            }
            registrations.addAll(created);
        }
    }

    private void triggerQuickCapture(final long expectedGeneration) {
        if (generation.get() != expectedGeneration) {
            return;
        }
        final List<String> selected = readSelectedObjectIds();
        if (selected.isEmpty()) {
            reportNotice(text("status.selectionEmpty"), true);
            return;
        }
        final Optional<ShapeCopyPasteService> serviceOpt = resolveShapeCopyPasteService();
        if (serviceOpt.isEmpty()) {
            reportNotice(ShapePasteErrorFormatter.formatStatus(Status.UNAVAILABLE, "", this::text), true);
            return;
        }
        try {
            final String modelId = readActiveModelId().orElse("");
            final ActiveSession session = sessionManager.capture(serviceOpt.get(), selected, modelId);
            syncOpenDialogSession();
            reportNotice(
                    MessageFormat.format(
                            text("status.captureSuccess"),
                            session.snapshot().entries().size(),
                            session.sessionId()),
                    false);
        } catch (final RuntimeException ex) {
            reportNotice(ShapePasteErrorFormatter.formatException(ex, resolveCapabilities(), this::text), true);
        }
    }

    private void triggerQuickApplyPreset(final long expectedGeneration, final boolean forceHorizontalMirrorPositions) {
        if (generation.get() != expectedGeneration) {
            return;
        }
        final Optional<ActiveSession> sessionOpt = sessionManager.activeSession();
        if (sessionOpt.isEmpty()) {
            reportNotice(text("error.noSnapshotCaptured"), true);
            return;
        }
        final List<String> targetIds = readSelectedObjectIds();
        if (targetIds.isEmpty()) {
            reportNotice(text("error.selectTargetObject"), true);
            return;
        }
        final Optional<ShapeCopyPasteService> serviceOpt = resolveShapeCopyPasteService();
        if (serviceOpt.isEmpty()) {
            reportNotice(ShapePasteErrorFormatter.formatStatus(Status.UNAVAILABLE, "", this::text), true);
            return;
        }
        final ShapePasteCapabilities caps = resolveCapabilities();
        if (forceHorizontalMirrorPositions && !caps.supportsSelectiveAttributesAndMirror()) {
            reportNotice(
                    ShapePasteErrorFormatter.formatStatus(
                            Status.UNSUPPORTED_VERSION, text("gating.requires52.mirror"), this::text),
                    true);
            return;
        }
        final ShapePastePreset preset = forceHorizontalMirrorPositions
                ? ShapePastePreset.POSITIONS_MIRROR_HORIZONTAL
                : presetStore.lastUsedPreset();
        final ShapeBlendPasteRequest request = preset.toRequest(sessionOpt.get().sessionId(), targetIds, caps);
        final ShapeCopyPasteResult[] holder = new ShapeCopyPasteResult[1];
        try {
            runWithinSelfMutationFence(() -> holder[0] = serviceOpt.get().blendPaste(request));
        } catch (final RuntimeException ex) {
            reportNotice(ShapePasteErrorFormatter.formatException(ex, caps, this::text), true);
            return;
        }
        final ShapeCopyPasteResult result = holder[0];
        if (result == null) {
            return;
        }
        if (!result.executed()) {
            reportNotice(ShapePasteErrorFormatter.formatResultError(result, this::text), true);
            return;
        }
        final String undoLabel = result.undoLabel().isBlank() ? text("status.undoDefault") : result.undoLabel();
        reportNotice(
                MessageFormat.format(
                        text("status.pasteSuccess"),
                        result.affectedObjectIds().size(),
                        undoLabel,
                        String.format(Locale.ROOT, "%.0f%%", result.appliedWeight() * 100.0f)),
                false);
    }

    private void openWorkbench(final long expectedGeneration) {
        if (generation.get() != expectedGeneration || GraphicsEnvironment.isHeadless()) {
            return;
        }
        final ShapePasteWorkbenchDialog existing;
        synchronized (windowLock) {
            existing = activeDialog;
        }
        if (existing != null && existing.isDisplayable()) {
            final Optional<ShapePasteModelSnapshot> fresh = captureActiveModelSnapshot();
            if (fresh.isEmpty()) {
                existing.markModelUnavailable();
                showNoticeDialog(existing, text("error.noActiveModel"), true);
                return;
            }
            if (existing.isModelUnavailable()
                    || existing.isModelStale()
                    || !Objects.equals(existing.boundModelId(), fresh.get().modelId())) {
                existing.rebindSnapshot(fresh.get());
            } else {
                existing.syncSessionDisplay();
            }
            existing.toFront();
            existing.requestFocus();
            return;
        }
        final Optional<ShapePasteModelSnapshot> snapshotOpt = captureActiveModelSnapshot();
        if (snapshotOpt.isEmpty()) {
            showNoticeDialog(null, text("error.noActiveModel"), true);
            return;
        }
        final ShapePasteWorkbenchDialog dialog = new ShapePasteWorkbenchDialog(
                null,
                snapshotOpt.get(),
                this::text,
                this::readSelectedObjectIds,
                this::captureActiveModelSnapshot,
                this::resolveShapeCopyPasteService,
                this::resolvePluginStorage,
                sessionManager,
                presetStore,
                safeLogger(context),
                () -> {
                    synchronized (windowLock) {
                        if (activeDialog != null && !activeDialog.isDisplayable()) {
                            activeDialog = null;
                        }
                    }
                },
                this::runWithinSelfMutationFence);
        synchronized (windowLock) {
            if (generation.get() != expectedGeneration) {
                dialog.dispose();
                return;
            }
            activeDialog = dialog;
        }
        dialog.setVisible(true);
    }

    private void notifyDialogOfExternalChange(final boolean syncSessionOnly) {
        final long expectedGen = generation.get();
        final UiScheduler scheduler = cachedUiScheduler;
        if (scheduler == null || GraphicsEnvironment.isHeadless()) {
            return;
        }
        final long expectedEpoch;
        synchronized (windowLock) {
            if (activeDialog == null) {
                return;
            }
            expectedEpoch = activeDialog.snapshotEpoch();
        }
        scheduler.runOnUiThread(() -> {
            if (generation.get() != expectedGen || GraphicsEnvironment.isHeadless()) {
                return;
            }
            final ShapePasteWorkbenchDialog dialog;
            synchronized (windowLock) {
                dialog = activeDialog;
            }
            if (dialog != null && dialog.isDisplayable()) {
                dialog.markModelStaleIfEpochMatches(expectedEpoch);
                if (syncSessionOnly) {
                    dialog.syncSessionDisplay();
                }
            }
        });
    }

    private void syncOpenDialogSession() {
        final ShapePasteWorkbenchDialog dialog;
        synchronized (windowLock) {
            dialog = activeDialog;
        }
        if (dialog != null && dialog.isDisplayable()) {
            dialog.syncSessionDisplay();
        }
    }

    private void runWithinSelfMutationFence(final Runnable action) {
        selfMutationDepth.incrementAndGet();
        try {
            action.run();
        } finally {
            selfMutationDepth.decrementAndGet();
        }
    }

    private void reportNotice(final String message, final boolean warning) {
        final PluginLogger logger = safeLogger(context);
        if (logger != null) {
            if (warning) {
                logger.warn(message);
            } else {
                logger.info(message);
            }
        }
        final ShapePasteWorkbenchDialog dialog;
        synchronized (windowLock) {
            dialog = activeDialog;
        }
        if (dialog != null && dialog.isDisplayable()) {
            dialog.syncSessionDisplay();
            return;
        }
        if (warning && !GraphicsEnvironment.isHeadless()) {
            showNoticeDialog(null, message, true);
        }
    }

    private void showNoticeDialog(final Window owner, final String message, final boolean warning) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final Window resolvedOwner = owner != null ? owner : TurboismWindowFactory.editorOwner();
        final JDialog dialog = TurboismWindowFactory.dialog(resolvedOwner, text("workbench.dialog.title"), true);
        if (dialog == null) {
            return;
        }
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        final JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(TurboismThemeTokens.surfaceBackground());
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));

        final JTextArea area = new JTextArea(message);
        area.setEditable(false);
        area.setFocusable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        if (warning) {
            final TurboismThemeTokens.BannerColors warn = TurboismThemeTokens.warningBanner();
            area.setBackground(warn.background());
            area.setForeground(warn.foreground());
            area.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(warn.border()), BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        } else {
            area.setBackground(TurboismThemeTokens.surfaceBackground());
            area.setForeground(TurboismThemeTokens.textPrimary());
            area.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        }
        area.setPreferredSize(new Dimension(420, 76));
        root.add(area, BorderLayout.CENTER);

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setOpaque(false);
        final JButton okButton = new JButton(text("button.ok"));
        okButton.addActionListener(e -> dialog.dispose());
        buttons.add(okButton);
        root.add(buttons, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(okButton);
        SwingDialogShortcuts.installEscapeToDispose(dialog, NOTICE_ESCAPE_ACTION_KEY, dialog::dispose);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(resolvedOwner);
        dialog.setVisible(true);
    }

    private Optional<ShapePasteModelSnapshot> captureActiveModelSnapshot() {
        final Optional<CubismFacade> cubismOpt = resolveCubismFacade();
        if (cubismOpt.isEmpty()) {
            return Optional.empty();
        }
        try {
            final CubismFacade cubism = cubismOpt.get();
            if (!cubism.model().isAvailable()) {
                return Optional.empty();
            }
            final CubismModel model = cubism.model().active();
            if (model == null) {
                return Optional.empty();
            }
            final ShapePasteCapabilities capabilities = ShapePasteCapabilities.resolve(cubism);
            return Optional.of(ShapePasteModelSnapshot.capture(model, capabilities));
        } catch (final RuntimeException ex) {
            return Optional.empty();
        }
    }

    private ShapePasteCapabilities resolveCapabilities() {
        return resolveCubismFacade().map(ShapePasteCapabilities::resolve).orElse(ShapePasteCapabilities.forVersion(""));
    }

    private Optional<String> readActiveModelId() {
        final Optional<CubismFacade> cubismOpt = resolveCubismFacade();
        if (cubismOpt.isEmpty()) {
            return Optional.empty();
        }
        try {
            final CubismFacade cubism = cubismOpt.get();
            if (!cubism.model().isAvailable()) {
                return Optional.empty();
            }
            final CubismModel model = cubism.model().active();
            if (model == null || model.id() == null) {
                return Optional.empty();
            }
            final String id = model.id().value();
            return id == null || id.isBlank() ? Optional.empty() : Optional.of(id);
        } catch (final RuntimeException ex) {
            return Optional.empty();
        }
    }

    private Optional<ShapeCopyPasteService> resolveShapeCopyPasteService() {
        final Optional<CubismFacade> cubismOpt = resolveCubismFacade();
        if (cubismOpt.isEmpty()) {
            return Optional.empty();
        }
        try {
            final CubismFacade cubism = cubismOpt.get();
            final ShapeCopyPasteService service = cubism.shapeCopyPaste();
            if (service == null || service == ShapeCopyPasteService.unavailable()) {
                return Optional.empty();
            }
            return Optional.of(service);
        } catch (final RuntimeException ex) {
            return Optional.empty();
        }
    }

    private List<String> readSelectedObjectIds() {
        final Optional<SelectionQueryService> queryOpt = resolveSelectionQueryService();
        if (queryOpt.isEmpty()) {
            return List.of();
        }
        final SelectionQueryService service = queryOpt.get();
        if (!service.isAvailable()) {
            return List.of();
        }
        try {
            final SelectionSummary summary = service.currentSelection();
            if (summary == null) {
                return List.of();
            }
            final Set<String> ordered = new LinkedHashSet<>();
            for (final ModelObjectId id : summary.selectedModelObjectIds()) {
                if (id != null && !id.value().isBlank()) {
                    ordered.add(id.value());
                }
            }
            if (ordered.isEmpty()) {
                for (final ArtMeshId id : summary.selectedArtMeshIds()) {
                    if (id != null && !id.value().isBlank()) {
                        ordered.add(id.value());
                    }
                }
                for (final DeformerId id : summary.selectedDeformerIds()) {
                    if (id != null && !id.value().isBlank()) {
                        ordered.add(id.value());
                    }
                }
            }
            return List.copyOf(ordered);
        } catch (final CubismServiceException | RuntimeException ex) {
            return List.of();
        }
    }

    private PluginStorage resolvePluginStorage() {
        final PluginContext ctx = context;
        if (ctx != null) {
            try {
                final PluginStorage direct = ctx.storage();
                if (direct != null) {
                    return direct;
                }
            } catch (final AssertionError | RuntimeException ignored) {
                // Fall back to service directory.
            }
        }
        return findOptional(PluginStorage.class).orElse(PluginStorage.unavailable());
    }

    private Optional<ActionRegistry> resolveActionRegistry() {
        final PluginContext ctx = context;
        if (ctx != null) {
            try {
                final ActionRegistry direct = ctx.actions();
                if (direct != null) {
                    return Optional.of(direct);
                }
            } catch (final AssertionError | RuntimeException ignored) {
                // Fall back to service directory.
            }
        }
        return findOptional(ActionRegistry.class);
    }

    private Optional<MenuRegistry> resolveMenuRegistry() {
        final PluginContext ctx = context;
        if (ctx != null) {
            try {
                final MenuRegistry direct = ctx.menus();
                if (direct != null) {
                    return Optional.of(direct);
                }
            } catch (final AssertionError | RuntimeException ignored) {
                // Fall back to service directory.
            }
        }
        return findOptional(MenuRegistry.class);
    }

    private Optional<UiScheduler> resolveUiScheduler() {
        final PluginContext ctx = context;
        if (ctx != null) {
            try {
                final UiScheduler direct = ctx.uiScheduler();
                if (direct != null) {
                    return Optional.of(direct);
                }
            } catch (final AssertionError | RuntimeException ignored) {
                // Fall back to service directory.
            }
        }
        return findOptional(UiScheduler.class);
    }

    private Optional<CubismFacade> resolveCubismFacade() {
        final PluginContext ctx = context;
        if (ctx != null) {
            try {
                final CubismFacade direct = ctx.cubism();
                if (direct != null) {
                    return Optional.of(direct);
                }
            } catch (final AssertionError | RuntimeException ignored) {
                // Fall back to service directory.
            }
        }
        return findOptional(CubismFacade.class);
    }

    private Optional<SelectionQueryService> resolveSelectionQueryService() {
        final PluginContext ctx = context;
        if (ctx != null) {
            try {
                final SelectionQueryService direct = ctx.selectionQuery();
                if (direct != null) {
                    return Optional.of(direct);
                }
            } catch (final AssertionError | RuntimeException ignored) {
                // Fall back to service directory.
            }
        }
        return findOptional(SelectionQueryService.class);
    }

    private static Registration registerAction(
            final ActionRegistry registry, final String id, final String label, final Runnable callback) {
        return registry.register(id, new ActionRegistry.Action() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String label() {
                return label;
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return ignored -> callback.run();
            }
        });
    }

    private String text(final String key) {
        final PluginContext ctx = context;
        if (ctx == null) {
            return key;
        }
        try {
            return ctx.localization().text(key);
        } catch (final AssertionError | RuntimeException ignored) {
            return key;
        }
    }

    private <T> Optional<T> findOptional(final Class<T> type) {
        final PluginContext ctx = context;
        if (ctx == null) {
            return Optional.empty();
        }
        try {
            return ctx.services().find(type);
        } catch (final AssertionError | UnsupportedOperationException ignored) {
            return Optional.empty();
        }
    }

    private static PluginLogger safeLogger(final PluginContext ctx) {
        if (ctx == null) {
            return null;
        }
        try {
            return ctx.logger();
        } catch (final AssertionError | RuntimeException ignored) {
            return null;
        }
    }
}

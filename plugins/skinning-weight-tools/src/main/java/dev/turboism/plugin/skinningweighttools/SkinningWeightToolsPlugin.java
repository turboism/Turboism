package dev.turboism.plugin.skinningweighttools;

import dev.turboism.plugin.skinningweighttools.domain.SkinningCanvasOverlayCoordinator;
import dev.turboism.plugin.skinningweighttools.domain.SkinningCleanupPreset;
import dev.turboism.plugin.skinningweighttools.domain.SkinningErrorFormatter;
import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot;
import dev.turboism.plugin.skinningweighttools.ui.SkinningWeightWorkbenchDialog;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.UiHostCapabilityService;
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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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
 * First-party standalone non-modal Skinning Weight Workbench plugin.
 *
 * <p>Provides interactive parity with {@link SkinningWeightTransferService} inside Cubism Editor:
 * cross-mesh Glue weight transfer with dry-run statistics and {@link CanvasOverlaySurface}
 * unmatched-vertex highlighting, plus weight pruning/normalization and quick cleanup presets.
 * Purely event-driven with zero timers or polling loops.</p>
 */
public final class SkinningWeightToolsPlugin implements TurboismPlugin {

    /** Action ID opening the Skinning Weight Workbench on the default Transfer tab. */
    public static final String OPEN_WORKBENCH_ACTION_ID = "dev.turboism.plugin.skinning-weight-tools.open-workbench";
    /** Action ID opening the workbench on the Weight Transfer tab. */
    public static final String OPEN_TRANSFER_ACTION_ID = "dev.turboism.plugin.skinning-weight-tools.open-transfer";
    /** Action ID opening the workbench on the Weight Cleanup tab. */
    public static final String OPEN_CLEANUP_ACTION_ID = "dev.turboism.plugin.skinning-weight-tools.open-cleanup";
    /** Action ID for quick weight normalization preset. */
    public static final String QUICK_NORMALIZE_ACTION_ID = "dev.turboism.plugin.skinning-weight-tools.quick-normalize";
    /** Action ID for quick prune-below-0.01 preset. */
    public static final String QUICK_PRUNE_001_ACTION_ID = "dev.turboism.plugin.skinning-weight-tools.quick-prune-001";
    /** Action ID for quick limit-max-4-influences preset. */
    public static final String QUICK_LIMIT_4_ACTION_ID = "dev.turboism.plugin.skinning-weight-tools.quick-limit-4";

    private static final int MENU_ORDER_WORKBENCH = 152;
    private static final int MENU_ORDER_TRANSFER = 153;
    private static final int MENU_ORDER_CLEANUP = 154;
    private static final int MENU_ORDER_QUICK_NORMALIZE = 155;
    private static final int MENU_ORDER_QUICK_PRUNE = 156;
    private static final int MENU_ORDER_QUICK_LIMIT_4 = 157;

    private static final String NOTICE_ESCAPE_ACTION_KEY = "closeSkinningNoticeDialog";
    private static final Duration TEARDOWN_TIMEOUT = Duration.ofSeconds(2);

    private final Object windowLock = new Object();
    private final AtomicLong generation = new AtomicLong();
    private final AtomicInteger selfMutationDepth = new AtomicInteger();
    private final SkinningCanvasOverlayCoordinator overlayCoordinator = new SkinningCanvasOverlayCoordinator();
    private final List<Registration> registrations = new ArrayList<>();

    private PluginContext context;
    private UiScheduler cachedUiScheduler;
    private SkinningWeightWorkbenchDialog activeDialog;

    /** Creates the Skinning Weight Workbench plugin instance. */
    public SkinningWeightToolsPlugin() {}

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.cachedUiScheduler = resolveUiScheduler().orElse(null);
    }

    @Override
    public void enable() {
        if (context == null) {
            throw new IllegalStateException("Skinning Weight Workbench must be initialized before enable.");
        }
        disable();
        final long currentGen = generation.incrementAndGet();
        registerActionsAndMenus(currentGen);
        findOptional(UiHostCapabilityService.class)
                .ifPresent(uiHost -> overlayCoordinator.attach(uiHost, safeLogger(context)));
    }

    /**
     * Marks the open workbench stale and clears any canvas preview when Undo/Redo or authoring
     * history transactions settle.
     *
     * @param event history lifecycle after event
     */
    @SubscribeEvent
    public void onHistoryAfter(final HistoryLifecycleEvent.After event) {
        invalidateWorkbenchAndOverlay();
    }

    /**
     * Marks the open workbench stale and clears any canvas preview when the active project document
     * changes.
     *
     * @param event project document lifecycle after event
     */
    @SubscribeEvent
    public void onProjectDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        invalidateWorkbenchAndOverlay();
    }

    /**
     * Marks the open workbench stale and clears any canvas preview when model objects (ArtMeshes or
     * Glues) are created, deleted, renamed, or reparented.
     *
     * @param event model object lifecycle after event
     */
    @SubscribeEvent
    public void onModelObjectAfter(final ModelObjectLifecycleEvent.After event) {
        invalidateWorkbenchAndOverlay();
    }

    /**
     * Marks the open workbench stale and clears any canvas preview when ArtMesh geometry changes.
     *
     * @param event drawable geometry after event
     */
    @SubscribeEvent
    public void onDrawableGeometryAfter(final DrawableGeometryEvent.After event) {
        invalidateWorkbenchAndOverlay();
    }

    @Override
    public void disable() {
        final SkinningWeightWorkbenchDialog dialogToDispose;
        final CanvasOverlaySurface surfaceToClose;
        final List<Registration> toClose;
        synchronized (windowLock) {
            generation.incrementAndGet();
            dialogToDispose = activeDialog;
            activeDialog = null;
            surfaceToClose = overlayCoordinator.detachSurface();
            toClose = List.copyOf(registrations);
            registrations.clear();
        }
        SkinningCanvasOverlayCoordinator.closeDetached(surfaceToClose);
        for (final Registration reg : toClose) {
            try {
                reg.close();
            } catch (final RuntimeException ignored) {
                // Best-effort registration cleanup.
            }
        }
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
    SkinningWeightWorkbenchDialog activeDialogForTest() {
        synchronized (windowLock) {
            return activeDialog;
        }
    }

    /** Returns the canvas overlay coordinator (for lifecycle tests). */
    SkinningCanvasOverlayCoordinator overlayCoordinatorForTest() {
        return overlayCoordinator;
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
        final String workbenchLabel = text("action.openWorkbench.label");
        final String transferLabel = text("action.openTransfer.label");
        final String cleanupLabel = text("action.openCleanup.label");
        final String normalizeLabel = text("action.quickNormalize.label");
        final String pruneLabel = text("action.quickPrune001.label");
        final String limit4Label = text("action.quickLimit4.label");

        created.add(registerAction(
                actions,
                OPEN_WORKBENCH_ACTION_ID,
                workbenchLabel,
                () -> scheduler.runOnUiThread(() ->
                        openWorkbench(enabledGeneration, SkinningWeightWorkbenchDialog.TAB_WEIGHT_TRANSFER, null))));
        created.add(registerAction(
                actions,
                OPEN_TRANSFER_ACTION_ID,
                transferLabel,
                () -> scheduler.runOnUiThread(() ->
                        openWorkbench(enabledGeneration, SkinningWeightWorkbenchDialog.TAB_WEIGHT_TRANSFER, null))));
        created.add(registerAction(
                actions,
                OPEN_CLEANUP_ACTION_ID,
                cleanupLabel,
                () -> scheduler.runOnUiThread(() ->
                        openWorkbench(enabledGeneration, SkinningWeightWorkbenchDialog.TAB_WEIGHT_CLEANUP, null))));
        created.add(registerAction(
                actions,
                QUICK_NORMALIZE_ACTION_ID,
                normalizeLabel,
                () -> scheduler.runOnUiThread(
                        () -> triggerQuickCleanup(enabledGeneration, SkinningCleanupPreset.NORMALIZE_ONLY))));
        created.add(registerAction(
                actions,
                QUICK_PRUNE_001_ACTION_ID,
                pruneLabel,
                () -> scheduler.runOnUiThread(
                        () -> triggerQuickCleanup(enabledGeneration, SkinningCleanupPreset.PRUNE_001))));
        created.add(registerAction(
                actions,
                QUICK_LIMIT_4_ACTION_ID,
                limit4Label,
                () -> scheduler.runOnUiThread(
                        () -> triggerQuickCleanup(enabledGeneration, SkinningCleanupPreset.LIMIT_4))));

        if (menusOpt.isPresent()) {
            final MenuRegistry menus = menusOpt.get();
            final String group = text("menu.turboism.group");
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + workbenchLabel, OPEN_WORKBENCH_ACTION_ID, MENU_ORDER_WORKBENCH)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + group + "/" + transferLabel, OPEN_TRANSFER_ACTION_ID, MENU_ORDER_TRANSFER)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + group + "/" + cleanupLabel, OPEN_CLEANUP_ACTION_ID, MENU_ORDER_CLEANUP)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + group + "/" + normalizeLabel,
                    QUICK_NORMALIZE_ACTION_ID,
                    MENU_ORDER_QUICK_NORMALIZE)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + group + "/" + pruneLabel, QUICK_PRUNE_001_ACTION_ID, MENU_ORDER_QUICK_PRUNE)));
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + group + "/" + limit4Label, QUICK_LIMIT_4_ACTION_ID, MENU_ORDER_QUICK_LIMIT_4)));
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

    private void triggerQuickCleanup(final long expectedGeneration, final SkinningCleanupPreset preset) {
        if (generation.get() != expectedGeneration) {
            return;
        }
        final List<String> selectedArtMeshes = readSelectedArtMeshIds();
        if (selectedArtMeshes.isEmpty()) {
            openWorkbench(expectedGeneration, SkinningWeightWorkbenchDialog.TAB_WEIGHT_CLEANUP, preset);
            return;
        }
        final Optional<SkinningWeightTransferService> serviceOpt = resolveTransferService();
        if (serviceOpt.isEmpty()) {
            if (!GraphicsEnvironment.isHeadless()) {
                showNoticeDialog(null, text("error.noActiveModel"), true);
            }
            return;
        }
        final String artMeshId = selectedArtMeshes.get(0);
        try {
            final WeightCleanupResult result = serviceOpt.get().cleanupWeights(preset.toRequest(artMeshId, false));
            final String summary = MessageFormat.format(
                    text("quickCleanup.success"),
                    text(preset.labelKey()),
                    artMeshId,
                    result.prunedBindingCount(),
                    result.modifiedVertices());
            final PluginLogger logger = safeLogger(context);
            if (logger != null) {
                logger.info(summary);
            }
            if (!GraphicsEnvironment.isHeadless()) {
                showNoticeDialog(null, summary, false);
            }
        } catch (final RuntimeException ex) {
            final String formatted = SkinningErrorFormatter.format(ex, this::text);
            final PluginLogger logger = safeLogger(context);
            if (logger != null) {
                logger.warn(formatted);
            }
            if (!GraphicsEnvironment.isHeadless()) {
                showNoticeDialog(null, formatted, true);
            }
        }
    }

    private void openWorkbench(
            final long expectedGeneration, final int initialTab, final SkinningCleanupPreset initialPreset) {
        if (generation.get() != expectedGeneration || GraphicsEnvironment.isHeadless()) {
            return;
        }
        final SkinningWeightWorkbenchDialog existing;
        synchronized (windowLock) {
            existing = activeDialog;
        }
        if (existing != null && existing.isDisplayable()) {
            if (!existing.isModelUnavailable() && !existing.isModelStale()) {
                final Optional<String> activeModelIdOpt = readActiveModelId();
                if (activeModelIdOpt.isEmpty()) {
                    existing.markModelUnavailable();
                    showNoticeDialog(existing, text("error.noActiveModel"), true);
                    return;
                }
                if (!Objects.equals(existing.boundModelId(), activeModelIdOpt.get())) {
                    final Optional<SkinningModelSnapshot> snapshotOpt = captureActiveModelSnapshot();
                    if (snapshotOpt.isEmpty()) {
                        existing.markModelUnavailable();
                        showNoticeDialog(existing, text("error.noActiveModel"), true);
                        return;
                    }
                    existing.rebindSnapshot(snapshotOpt.get());
                }
            } else {
                final Optional<SkinningModelSnapshot> snapshotOpt = captureActiveModelSnapshot();
                if (snapshotOpt.isEmpty()) {
                    existing.markModelUnavailable();
                    showNoticeDialog(existing, text("error.noActiveModel"), true);
                    return;
                }
                existing.rebindSnapshot(snapshotOpt.get());
            }
            if (initialPreset != null) {
                existing.openCleanupPreset(initialPreset);
            } else {
                existing.selectTab(initialTab);
            }
            existing.toFront();
            existing.requestFocus();
            return;
        }
        final Optional<SkinningModelSnapshot> snapshotOpt = captureActiveModelSnapshot();
        if (snapshotOpt.isEmpty()) {
            showNoticeDialog(null, text("error.noActiveModel"), true);
            return;
        }
        final SkinningWeightWorkbenchDialog dialog = new SkinningWeightWorkbenchDialog(
                null,
                snapshotOpt.get(),
                this::text,
                this::readSelectedArtMeshIds,
                this::captureActiveModelSnapshot,
                this::resolveTransferService,
                this::resolveTargetVertexPositions,
                overlayCoordinator,
                safeLogger(context),
                () -> {
                    synchronized (windowLock) {
                        if (activeDialog != null && !activeDialog.isDisplayable()) {
                            activeDialog = null;
                        }
                    }
                },
                this::runWithinSelfMutationFence);
        if (initialPreset != null) {
            dialog.openCleanupPreset(initialPreset);
        } else {
            dialog.selectTab(initialTab);
        }
        synchronized (windowLock) {
            if (generation.get() != expectedGeneration) {
                dialog.dispose();
                return;
            }
            activeDialog = dialog;
        }
        dialog.setVisible(true);
    }

    private void runWithinSelfMutationFence(final Runnable action) {
        selfMutationDepth.incrementAndGet();
        try {
            action.run();
        } finally {
            selfMutationDepth.decrementAndGet();
        }
    }

    private void invalidateWorkbenchAndOverlay() {
        overlayCoordinator.invalidateGeometryCache();
        overlayCoordinator.clearPreview();
        if (selfMutationDepth.get() > 0) {
            return;
        }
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
            final SkinningWeightWorkbenchDialog dialog;
            synchronized (windowLock) {
                dialog = activeDialog;
            }
            if (dialog != null && dialog.isDisplayable()) {
                dialog.markModelStaleIfEpochMatches(expectedEpoch);
            }
        });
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
        area.setPreferredSize(new Dimension(400, 72));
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
            if (model == null) {
                return Optional.empty();
            }
            final String id = model.id().value();
            return id == null || id.isBlank() ? Optional.empty() : Optional.of(id);
        } catch (final RuntimeException ex) {
            return Optional.empty();
        }
    }

    private List<Point2> resolveTargetVertexPositions(final String artMeshId, final GeometrySpace space) {
        if (artMeshId == null || artMeshId.isBlank()) {
            return List.of();
        }
        final Optional<CubismFacade> cubismOpt = resolveCubismFacade();
        if (cubismOpt.isEmpty()) {
            return List.of();
        }
        try {
            final CubismFacade cubism = cubismOpt.get();
            if (!cubism.model().isAvailable()) {
                return List.of();
            }
            final CubismModel model = cubism.model().active();
            if (model == null) {
                return List.of();
            }
            return SkinningModelSnapshot.readTargetVertexPositions(model, artMeshId, space);
        } catch (final RuntimeException ex) {
            return List.of();
        }
    }

    private Optional<SkinningModelSnapshot> captureActiveModelSnapshot() {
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
            return Optional.of(SkinningModelSnapshot.capture(model));
        } catch (final RuntimeException ex) {
            return Optional.empty();
        }
    }

    private Optional<SkinningWeightTransferService> resolveTransferService() {
        final Optional<CubismFacade> cubismOpt = resolveCubismFacade();
        if (cubismOpt.isEmpty()) {
            return Optional.empty();
        }
        try {
            final CubismFacade cubism = cubismOpt.get();
            if (!cubism.model().isAvailable()) {
                return Optional.empty();
            }
            return Optional.of(cubism.skinningWeightTransfer());
        } catch (final RuntimeException ex) {
            return Optional.empty();
        }
    }

    private List<String> readSelectedArtMeshIds() {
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
            if (summary == null || summary.selectedArtMeshIds().isEmpty()) {
                return List.of();
            }
            final List<String> ids =
                    new ArrayList<>(summary.selectedArtMeshIds().size());
            for (final ArtMeshId id : summary.selectedArtMeshIds()) {
                if (id != null && !id.value().isBlank()) {
                    ids.add(id.value());
                }
            }
            return List.copyOf(ids);
        } catch (final CubismServiceException | RuntimeException ex) {
            return List.of();
        }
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

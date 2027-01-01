package dev.turboism.plugin.modeltemplateworkbench;

import dev.turboism.plugin.modeltemplateworkbench.ui.ModelTemplateWorkbenchDialog;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.UserFileAccessService;
import java.awt.GraphicsEnvironment;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * First-party non-modal Model Template Workbench plugin.
 *
 * <p>Provides an event-driven visual workbench over {@link ModelTemplateService} on Cubism
 * 5.1.00–5.3.05 (catalog browsing, create/import/delete, dry-run ArtMesh mapping preview and
 * inline editing, full {@code IdMergeMode} and {@code MergeOptions} controls) and a clean
 * degraded {@code .cmo3} fallback via {@code EditorFileCommand.MODELING_TEMPLATE} on Cubism
 * 5.0.00–5.0.06. Purely event-driven with zero timers or polling loops.</p>
 */
public final class ModelTemplateWorkbenchPlugin implements TurboismPlugin {

    /** Action ID opening the Model Template Workbench dialog. */
    public static final String OPEN_WORKBENCH_ACTION_ID = "dev.turboism.plugin.model-template-workbench.open-workbench";

    private static final int MENU_ORDER_WORKBENCH = 158;
    private static final Duration TEARDOWN_TIMEOUT = Duration.ofSeconds(2);

    private final Object windowLock = new Object();
    private final AtomicLong generation = new AtomicLong();
    private final List<Registration> registrations = new ArrayList<>();

    private PluginContext context;
    private UiScheduler cachedUiScheduler;
    private ModelTemplateWorkbenchDialog activeDialog;

    /** Creates the Model Template Workbench plugin instance. */
    public ModelTemplateWorkbenchPlugin() {}

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.cachedUiScheduler = resolveUiScheduler().orElse(null);
    }

    @Override
    public void enable() {
        if (context == null) {
            throw new IllegalStateException("Model Template Workbench must be initialized before enable.");
        }
        disable();
        final long currentGen = generation.incrementAndGet();
        registerActionsAndMenus(currentGen);
    }

    /**
     * Refreshes the template catalog or marks the preview stale when a model-template operation
     * settles.
     *
     * @param event model-template lifecycle after event
     */
    @SubscribeEvent
    public void onModelTemplateAfter(final ModelTemplateLifecycleEvent.After event) {
        if (event == null || !event.succeeded()) {
            return;
        }
        final boolean catalogMutated =
                switch (event.operation()) {
                    case CREATE, IMPORT, DELETE -> true;
                    case APPLY, APPLY_FILE -> false;
                };
        dispatchToActiveDialog(dialog -> {
            if (catalogMutated) {
                dialog.refreshCatalog();
            } else {
                dialog.markPreviewStale();
            }
        });
    }

    /**
     * Marks the active preview stale and re-checks template availability when the active project
     * document changes.
     *
     * @param event project document lifecycle after event
     */
    @SubscribeEvent
    public void onProjectDocumentAfter(final ProjectDocumentLifecycleEvent.After event) {
        dispatchToActiveDialog(dialog -> {
            if (dialog.isLegacyFallbackActive()) {
                dialog.refreshCatalog();
            } else {
                dialog.markPreviewStale();
            }
        });
    }

    /**
     * Marks the active preview stale when model objects are created, deleted, renamed, or
     * reparented.
     *
     * @param event model object lifecycle after event
     */
    @SubscribeEvent
    public void onModelObjectAfter(final ModelObjectLifecycleEvent.After event) {
        dispatchToActiveDialog(ModelTemplateWorkbenchDialog::markPreviewStale);
    }

    /**
     * Marks the active preview stale when Undo/Redo or authoring history transactions settle.
     *
     * @param event history lifecycle after event
     */
    @SubscribeEvent
    public void onHistoryAfter(final HistoryLifecycleEvent.After event) {
        dispatchToActiveDialog(ModelTemplateWorkbenchDialog::markPreviewStale);
    }

    @Override
    public void disable() {
        final ModelTemplateWorkbenchDialog dialogToDispose;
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
    ModelTemplateWorkbenchDialog activeDialogForTest() {
        synchronized (windowLock) {
            return activeDialog;
        }
    }

    /** Returns the current enable generation counter (for lifecycle tests). */
    long generationForTest() {
        return generation.get();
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
        final String label = text("action.openWorkbench.label");
        created.add(registerAction(
                actions,
                OPEN_WORKBENCH_ACTION_ID,
                label,
                () -> scheduler.runOnUiThread(() -> openWorkbench(enabledGeneration))));

        if (menusOpt.isPresent()) {
            final MenuRegistry menus = menusOpt.get();
            created.add(menus.contribute(MenuRegistry.MenuContribution.of(
                    "Turboism/" + label, OPEN_WORKBENCH_ACTION_ID, MENU_ORDER_WORKBENCH)));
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

    private void openWorkbench(final long expectedGeneration) {
        if (generation.get() != expectedGeneration || GraphicsEnvironment.isHeadless()) {
            return;
        }
        final ModelTemplateWorkbenchDialog existing;
        synchronized (windowLock) {
            existing = activeDialog;
        }
        if (existing != null && existing.isDisplayable()) {
            existing.refreshCatalog();
            existing.bringToFront();
            return;
        }
        final UiScheduler scheduler = cachedUiScheduler;
        if (scheduler == null) {
            return;
        }
        final Optional<ModelTemplateWorkbenchDialog> dialogOpt = ModelTemplateWorkbenchDialog.create(
                this::text,
                this::resolveTemplateService,
                this::resolveUserFileAccessService,
                this::resolveEditorCommandService,
                scheduler,
                () -> generation.get() == expectedGeneration,
                safeLogger(context),
                () -> {
                    synchronized (windowLock) {
                        if (activeDialog != null && !activeDialog.isDisplayable()) {
                            activeDialog = null;
                        }
                    }
                });
        if (dialogOpt.isEmpty()) {
            return;
        }
        final ModelTemplateWorkbenchDialog dialog = dialogOpt.get();
        synchronized (windowLock) {
            if (generation.get() != expectedGeneration) {
                dialog.dispose();
                return;
            }
            activeDialog = dialog;
        }
        dialog.showDialog();
    }

    private void dispatchToActiveDialog(final Consumer<ModelTemplateWorkbenchDialog> action) {
        final long expectedGen = generation.get();
        final UiScheduler scheduler = cachedUiScheduler;
        if (scheduler == null || GraphicsEnvironment.isHeadless()) {
            return;
        }
        synchronized (windowLock) {
            if (activeDialog == null) {
                return;
            }
        }
        scheduler.runOnUiThread(() -> {
            if (generation.get() != expectedGen || GraphicsEnvironment.isHeadless()) {
                return;
            }
            final ModelTemplateWorkbenchDialog dialog;
            synchronized (windowLock) {
                dialog = activeDialog;
            }
            if (dialog != null && dialog.isDisplayable()) {
                action.accept(dialog);
            }
        });
    }

    private ModelTemplateService resolveTemplateService() {
        final Optional<CubismFacade> cubismOpt = resolveCubismFacade();
        if (cubismOpt.isEmpty()) {
            return ModelTemplateService.unavailable();
        }
        try {
            final ModelTemplateService service = cubismOpt.get().templates();
            return service == null ? ModelTemplateService.unavailable() : service;
        } catch (final RuntimeException ex) {
            return ModelTemplateService.unavailable();
        }
    }

    private UserFileAccessService resolveUserFileAccessService() {
        final PluginContext ctx = context;
        if (ctx != null) {
            try {
                final UserFileAccessService direct = ctx.userFiles();
                if (direct != null && direct.isAvailable()) {
                    return direct;
                }
            } catch (final AssertionError | RuntimeException ignored) {
                // Fall back to service directory.
            }
        }
        return findOptional(UserFileAccessService.class).orElse(UserFileAccessService.unavailable());
    }

    private EditorCommandService resolveEditorCommandService() {
        return findOptional(EditorCommandService.class).orElse(EditorCommandService.unavailable());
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

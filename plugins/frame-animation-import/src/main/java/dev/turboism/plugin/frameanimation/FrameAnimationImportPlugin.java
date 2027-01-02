package dev.turboism.plugin.frameanimation;

import dev.turboism.plugin.frameanimation.domain.FrameAnimationImportPlan;
import dev.turboism.plugin.frameanimation.domain.FrameAnimationImportResult;
import dev.turboism.plugin.frameanimation.service.FrameAnimationImportService;
import dev.turboism.plugin.frameanimation.service.FrameProgress;
import dev.turboism.plugin.frameanimation.ui.FrameAnimationDialog;
import dev.turboism.plugin.frameanimation.ui.FramePreferences;
import dev.turboism.plugin.frameanimation.ui.ImportOutcome;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.GraphicsEnvironment;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Official plugin entrypoint for importing sequence frame animations and binding keyform opacities.
 */
public final class FrameAnimationImportPlugin implements CubismPlugin {

    /** Action id. */
    public static final String ACTION_ID = "frameAnimation.import.open";
    /** Context menu part id. */
    public static final String CONTEXT_MENU_PART_ID = "frameAnimation.import.part";

    private static final String MENU_ROOT = "Turboism";
    private static final int MENU_ORDER = 150;

    private FrameAnimationImportService service;
    private PluginContext context;
    private PluginLocalization localization;
    private PluginLogger logger;
    private UiScheduler uiScheduler;
    private FramePreferences preferences;
    private volatile boolean enabled;

    /** Creates a new {@code FrameAnimationImportPlugin} instance. */
    public FrameAnimationImportPlugin() {}

    FrameAnimationImportPlugin(final FrameAnimationImportService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.localization = context.localization();
        this.logger = context.logger();
        this.uiScheduler = context.uiScheduler();
        if (service == null) {
            service = new FrameAnimationImportService(logger);
        }
        logger.info("FrameAnimationImportPlugin initialized");
    }

    @Override
    public void enable() {
        enabled = true;
        try {
            preferences = new FramePreferences(context);
            registerAction();
            context.disposableScope().register(contribute(CONTEXT_MENU_PART_ID, ContextMenuRegistry.Location.PART_TAB));
            context.disposableScope().register(contributeTopMenu());
        } catch (RuntimeException failure) {
            enabled = false;
            closeScopeQuietly();
            throw failure;
        }
        logger.info("FrameAnimationImportPlugin enabled: registered import action, context menus, and top-level menu");
    }

    @Override
    public void disable() {
        enabled = false;
        logger.info("FrameAnimationImportPlugin disabled");
    }

    @Override
    public void shutdown() {
        enabled = false;
        logger.info("FrameAnimationImportPlugin shutdown");
    }

    private void registerAction() {
        final Registration registration = context.actions().register(ACTION_ID, new ActionRegistry.Action() {
            @Override
            public String id() {
                return ACTION_ID;
            }

            @Override
            public String label() {
                return localization.text("action.label");
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return actionContext -> openDialog();
            }
        });
        context.disposableScope().register(registration);
    }

    private Registration contribute(final String id, final ContextMenuRegistry.Location location) {
        return context.services()
                .require(ContextMenuRegistry.class)
                .contribute(new ContextMenuRegistry.ContextMenuContribution(
                        id,
                        ACTION_ID,
                        localization.text("menu.import"),
                        null,
                        location,
                        location.supportedKinds(),
                        120,
                        selection -> true));
    }

    private Registration contributeTopMenu() {
        final String menuPath =
                MENU_ROOT + "/" + localization.text("menu.plugins") + "/" + localization.text("menu.import");
        return context.menus().contribute(MenuRegistry.MenuContribution.of(menuPath, ACTION_ID, MENU_ORDER));
    }

    void openDialog() {
        if (!enabled) {
            return;
        }
        if (!context.cubism().model().isAvailable()) {
            notify("frameAnimation.status.noModel", "WARNING", localization.text("status.noModel"));
            return;
        }

        final CubismModel model;
        try {
            model = context.cubism().model().active();
        } catch (IllegalStateException e) {
            notify("frameAnimation.status.noModel", "WARNING", localization.text("status.noModel"));
            return;
        }

        if (GraphicsEnvironment.isHeadless()) {
            logger.warn("Frame animation import cannot open in headless environment");
            return;
        }

        dispatchToUiThread(() -> showDialog(model));
    }

    private void dispatchToUiThread(final Runnable work) {
        final UiScheduler scheduler = uiScheduler;
        if (scheduler == null) {
            logger.warn("Frame animation import UI dispatch skipped: no UI scheduler");
            return;
        }
        try {
            scheduler.runOnUiThread(() -> {
                if (enabled) {
                    work.run();
                }
            });
        } catch (IllegalStateException fenced) {
            logger.warn("Frame animation import UI dispatch skipped: plugin generation is closed");
        }
    }

    private void showDialog(final CubismModel model) {
        final FrameAnimationDialog dialog =
                new FrameAnimationDialog(TurboismWindowFactory.editorOwner(), localization, preferences);
        dialog.showDialog((plan, progress) -> executeImport(model, plan, progress));
    }

    ImportOutcome executeImport(
            final CubismModel model, final FrameAnimationImportPlan plan, final FrameProgress progress) {
        try {
            final AuthoringTransactionService tx = context.cubism().authoringTransactions();
            final AuthoringTransactionResult<FrameAnimationImportResult> result =
                    service.execute(model, plan, tx, progress);

            if (result.outcome() == AuthoringTransactionOutcome.COMMITTED
                    && result.value().isPresent()) {
                final FrameAnimationImportResult res = result.value().get();
                notify(
                        "frameAnimation.status.success",
                        "INFO",
                        localization.format(
                                "status.success",
                                res.frameCount(),
                                res.parameterId().value()));
                return ImportOutcome.success();
            }
            final String reason = result.diagnosticId()
                    .filter(id -> !id.isBlank())
                    .orElseGet(() -> localization.text("status.transactionAborted"));
            final String failureMessage = localization.format("status.failed", reason);
            notify("frameAnimation.status.failed", "ERROR", failureMessage);
            return ImportOutcome.failure(failureMessage);
        } catch (Exception ex) {
            logger.error("Failed to execute frame animation import", ex);
            final String detail = ex.getMessage() != null && !ex.getMessage().isBlank()
                    ? ex.getMessage()
                    : ex.getClass().getSimpleName();
            final String failureMessage = localization.format("status.failed", detail);
            notify("frameAnimation.status.failed", "ERROR", failureMessage);
            return ImportOutcome.failure(failureMessage);
        }
    }

    private void notify(final String id, final String severity, final String message) {
        try {
            context.services()
                    .require(UiHostCapabilityService.class)
                    .notifyStatus(new StatusNotification(id, severity, message));
        } catch (Exception e) {
            if (logger != null) {
                logger.warn("Status notification failed: " + message);
            }
        }
    }

    private void closeScopeQuietly() {
        try {
            context.disposableScope().close();
        } catch (Exception closeFailure) {
            logger.warn("FrameAnimationImportPlugin close scope failed: " + closeFailure.getMessage());
        }
    }
}

package dev.turboism.plugin.parameterbatchtransfer;

import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferOutcome;
import dev.turboism.plugin.parameterbatchtransfer.domain.BatchTransferRow;
import dev.turboism.plugin.parameterbatchtransfer.service.ParameterBatchTransferService;
import dev.turboism.plugin.parameterbatchtransfer.ui.BatchTransferDialog;
import dev.turboism.plugin.parameterbatchtransfer.ui.BatchTransferProgressDialog;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import java.awt.GraphicsEnvironment;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.SwingUtilities;

/**
 * Official plugin shell for batch parameter-binding transfer.
 *
 * <p>enable() registers one action and three context-menu entries (Deformer tab,
 * Part tab, canvas) restricted to non-empty ART_MESH / WARP_DEFORMER /
 * ROTATION_DEFORMER selections. The action opens a modal Swing dialog listing
 * all bound parameters across the selected objects and applies confirmed rows
 * inside a single authoring transaction.</p>
 */
public final class ParameterBatchTransferPlugin implements CubismPlugin {

    /** Action id. */
    public static final String ACTION_ID = "parameter.batchTransfer.open";
    /** Context menu deformer id. */
    public static final String CONTEXT_MENU_DEFORMER_ID = "parameter.batchTransfer.deformer";
    /** Context menu part id. */
    public static final String CONTEXT_MENU_PART_ID = "parameter.batchTransfer.part";

    /** Context menu workspace id. */
    public static final String CONTEXT_MENU_WORKSPACE_ID = "parameter.batchTransfer.workspace";

    private static final String TRANSACTION_LABEL = "Batch Transfer Parameters";
    private static final int PROGRESS_OWNER_THRESHOLD = 16;
    private static final String KEY_DIALOG_TITLE = "dialog.title";
    private static final String KEY_PROGRESS_PREPARING = "dialog.progress.preparing";
    private static final String KEY_PROGRESS_APPLYING = "dialog.progress.applying";

    static final Set<ContextMenuRegistry.ObjectKind> OBJECT_KINDS = Set.of(
            ContextMenuRegistry.ObjectKind.ART_MESH,
            ContextMenuRegistry.ObjectKind.WARP_DEFORMER,
            ContextMenuRegistry.ObjectKind.ROTATION_DEFORMER);

    /** The batch-transfer entry appears when one or more supported objects are selected. */
    public static final Predicate<ContextMenuSelection> NON_EMPTY_SELECTION =
            selection -> selection != null && !selection.items().isEmpty();

    private ParameterBatchTransferService service;
    private PluginContext context;
    private PluginLocalization localization;
    private PluginLogger logger;
    private UiScheduler uiScheduler;
    private volatile boolean enabled;

    /** Creates a new {@code ParameterBatchTransferPlugin} instance. */
    public ParameterBatchTransferPlugin() {
        // service is created in init() once the plugin logger is available
    }

    ParameterBatchTransferPlugin(final ParameterBatchTransferService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.localization = context.localization();
        this.logger = context.logger();
        this.uiScheduler = context.uiScheduler();
        if (service == null) {
            service = new ParameterBatchTransferService(logger);
        }
        logger.info("ParameterBatchTransferPlugin initialized");
    }

    @Override
    public void enable() {
        enabled = true;
        try {
            registerAction();
            context.disposableScope()
                    .register(contribute(CONTEXT_MENU_DEFORMER_ID, ContextMenuRegistry.Location.DEFORMER_TAB));
            context.disposableScope().register(contribute(CONTEXT_MENU_PART_ID, ContextMenuRegistry.Location.PART_TAB));
            context.disposableScope()
                    .register(contribute(CONTEXT_MENU_WORKSPACE_ID, ContextMenuRegistry.Location.WORKSPACE_OBJECT));
        } catch (RuntimeException failure) {
            enabled = false;
            closeScopeQuietly();
            throw failure;
        }
        logger.info(
                "ParameterBatchTransferPlugin enabled: batch-transfer action and context-menu entries enrolled in disposable scope");
    }

    @Override
    public void disable() {
        enabled = false;
        logger.info("ParameterBatchTransferPlugin disabled");
    }

    @Override
    public void shutdown() {
        enabled = false;
        logger.info("ParameterBatchTransferPlugin shutdown");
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
                return actionContext ->
                        open(actionContext.contextMenuSelection().orElse(null));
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
                        localization.text("menu.batchTransfer"),
                        null,
                        location,
                        OBJECT_KINDS,
                        110,
                        NON_EMPTY_SELECTION));
    }

    /**
     * Context-menu entry point. Prepares the session on the host thread (fast
     * reads only), then opens the modal dialog asynchronously: the action
     * handler runs on the plugin work thread under a bounded budget, and a
     * blocking modal dialog would time the action out.
     */
    void open(final ContextMenuSelection selection) {
        if (!enabled) {
            return;
        }
        if (selection == null || selection.items().isEmpty()) {
            notify("parameter.batchTransfer.status.noSelection", "INFO", localization.text("status.noSelection"));
            return;
        }
        final Prepared prepared = prepare(selection);
        if (prepared == null) {
            return; // precondition notification already emitted
        }
        logger.info("PBT_OPEN items=" + selection.items().size()
                + " owners=" + prepared.owners.size()
                + " bound=" + prepared.session.bound().size()
                + " candidates=" + prepared.session.candidates().size());
        if (GraphicsEnvironment.isHeadless()) {
            logger.warn("Parameter batch transfer cannot open because the JVM is headless");
            return;
        }
        dispatchToUiThread(() -> {
            final BatchTransferDialog.SelectionResult selectionResult =
                    new BatchTransferDialog(localization, service, prepared.session).showDialog();
            if (selectionResult == null) {
                return; // cancelled
            }
            final List<BatchTransferRow> activeRows = service.activeRows(selectionResult.rows());
            if (activeRows.isEmpty()) {
                notifyOutcome(BatchTransferOutcome.of(0, 0));
                return;
            }
            final BatchTransferProgressDialog progress = BatchTransferProgressDialog.showNow(
                    localization.text(KEY_DIALOG_TITLE), localization.format(KEY_PROGRESS_APPLYING, activeRows.size()));
            // Yield one EDT turn so the disposed modal dialog and progress bar paint before the write runs.
            dispatchToUiThread(() -> {
                try {
                    applyInSingleTransaction(prepared.model, selectionResult.session(), selectionResult.rows());
                } finally {
                    BatchTransferProgressDialog.closeQuietly(progress);
                }
            });
        });
    }

    /**
     * Executes all active rows inside one ambient authoring transaction so Cubism coalesces
     * model-instance rebuilds, palette/canvas refreshes, and Undo into a single commit.
     */
    private void applyInSingleTransaction(
            final CubismModel model,
            final ParameterBatchTransferService.Session session,
            final List<BatchTransferRow> rows) {
        final List<BatchTransferRow> activeRows = service.activeRows(rows);
        if (activeRows.isEmpty()) {
            notifyOutcome(BatchTransferOutcome.of(0, 0));
            return;
        }
        if (!service.hasUniqueDestinations(session, activeRows)) {
            service.logDuplicateDestinations(activeRows);
            notifyOutcome(BatchTransferOutcome.of(0, activeRows.size()));
            return;
        }
        final AuthoringTransactionService transactions = authoringTransactionsOrNull();
        if (transactions == null) {
            notifyOutcome(service.apply(model, session, rows));
            return;
        }
        final AuthoringTransactionResult<BatchTransferOutcome> txResult = transactions.execute(
                AuthoringTransactionOptions.of(TRANSACTION_LABEL), () -> service.apply(model, session, rows));
        if (txResult.outcome() == AuthoringTransactionOutcome.UNAVAILABLE) {
            notifyOutcome(service.apply(model, session, rows));
            return;
        }
        if (txResult.successful() && txResult.value().isPresent()) {
            notifyOutcome(txResult.value().orElseThrow());
            return;
        }
        logger.warn("PBT_TX_FAILED outcome=" + txResult.outcome()
                + txResult.diagnosticId().map(id -> " diagnostic=" + id).orElse(""));
        notifyOutcome(BatchTransferOutcome.of(0, activeRows.size()));
    }

    private AuthoringTransactionService authoringTransactionsOrNull() {
        try {
            return context.cubism().authoringTransactions();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private void notifyOutcome(final BatchTransferOutcome outcome) {
        switch (outcome.status()) {
            case APPLIED ->
                notify(
                        "parameter.batchTransfer.status.applied",
                        "INFO",
                        localization.format("status.applied", outcome.applied()));
            case PARTIAL ->
                notify(
                        "parameter.batchTransfer.status.partial",
                        "WARNING",
                        localization.format("status.partial", outcome.applied(), outcome.failed()));
            case NO_CHANGES ->
                notify("parameter.batchTransfer.status.noChanges", "INFO", localization.text("status.noChanges"));
            default -> {}
        }
    }

    private void dispatchToUiThread(final Runnable work) {
        if (!enabled) {
            return;
        }
        final UiScheduler scheduler = uiScheduler;
        if (scheduler == null) {
            logger.warn("Parameter batch transfer UI dispatch skipped: no UI scheduler");
            return;
        }
        try {
            scheduler.runOnUiThread(() -> {
                if (enabled) {
                    work.run();
                }
            });
        } catch (IllegalStateException fenced) {
            logger.warn("Parameter batch transfer UI dispatch skipped: plugin generation is closed");
        }
    }

    private static final Duration HOST_PREPARE_TIMEOUT = Duration.ofSeconds(30);

    /** Host-thread session preparation; emits precondition notifications. */
    private Prepared prepare(final ContextMenuSelection selection) {
        try {
            return callOnHostThread(() -> {
                final BatchTransferProgressDialog progress = selection.items().size() >= PROGRESS_OWNER_THRESHOLD
                        ? BatchTransferProgressDialog.showNow(
                                localization.text(KEY_DIALOG_TITLE),
                                localization.format(
                                        KEY_PROGRESS_PREPARING,
                                        selection.items().size()))
                        : null;
                try {
                    final CubismModel model = context.cubism().model().active();
                    try (CubismModel.ReadScope ignored = model.openReadScope()) {
                        logger.info("PBT_PREPARE items=" + selection.items().size()
                                + " drawables=" + model.drawables().all().size()
                                + " deformers=" + model.deformers().all().size());
                        final List<ParameterBindingTarget> owners = resolveOwners(selection.items());
                        if (owners.isEmpty()) {
                            notify(
                                    "parameter.batchTransfer.status.noSelection",
                                    "INFO",
                                    localization.text("status.noSelection"));
                            return null;
                        }
                        final ParameterBatchTransferService.Session session = service.sessionFor(model, owners);
                        if (session.bound().isEmpty()) {
                            notify(
                                    "parameter.batchTransfer.status.noBoundParameters",
                                    "INFO",
                                    localization.text("status.noBoundParameters"));
                            return null;
                        }
                        return new Prepared(model, owners, session);
                    }
                } finally {
                    BatchTransferProgressDialog.closeQuietly(progress);
                }
            });
        } catch (RuntimeException failure) {
            if (!Thread.currentThread().isInterrupted()) {
                logger.warn("Parameter batch transfer preparation failed safely: " + failure);
            }
            return null;
        }
    }

    private <T> T callOnHostThread(final java.util.function.Supplier<T> action) {
        if (SwingUtilities.isEventDispatchThread()) {
            return action.get();
        }
        final UiScheduler scheduler = uiScheduler;
        if (scheduler == null) {
            throw new IllegalStateException("Parameter batch transfer UI dispatch skipped: no UI scheduler");
        }
        return scheduler.callOnUiThread(action, HOST_PREPARE_TIMEOUT);
    }

    private record Prepared(
            CubismModel model, List<ParameterBindingTarget> owners, ParameterBatchTransferService.Session session) {}

    private static List<ParameterBindingTarget> resolveOwners(final List<ContextMenuSelection.Item> items) {
        final Set<ParameterBindingTarget> owners = new LinkedHashSet<>();
        for (final ContextMenuSelection.Item item : items) {
            final ParameterBindingTarget owner = resolveOwner(item);
            if (owner != null) {
                owners.add(owner);
            }
        }
        return List.copyOf(owners);
    }

    private static ParameterBindingTarget resolveOwner(final ContextMenuSelection.Item item) {
        return switch (item.kind()) {
            case ART_MESH -> ParameterBindingTarget.artMesh(new ArtMeshId(item.id()));
            case WARP_DEFORMER -> ParameterBindingTarget.warpDeformer(new DeformerId(item.id()));
            case ROTATION_DEFORMER -> ParameterBindingTarget.rotationDeformer(new DeformerId(item.id()));
            default -> null;
        };
    }

    private void notify(final String id, final String severity, final String message) {
        context.services()
                .require(UiHostCapabilityService.class)
                .notifyStatus(new StatusNotification(id, severity, message));
    }

    private void closeScopeQuietly() {
        try {
            context.disposableScope().close();
        } catch (Exception closeFailure) {
            logger.warn("ParameterBatchTransferPlugin enable rollback close failed: " + closeFailure.getMessage());
        }
    }
}

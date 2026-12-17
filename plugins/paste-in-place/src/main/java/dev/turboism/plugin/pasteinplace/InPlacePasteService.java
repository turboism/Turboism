package dev.turboism.plugin.pasteinplace;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditSessionOptions;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Runs one structure-preserving duplicate: native copy/paste, then reposition every copy. */
final class InPlacePasteService {

    private static final String STATUS_ID = "paste-in-place.status";

    private final PluginContext context;
    private final PluginLocalization i18n;
    private final PluginLogger logger;
    private final Consumer<StatusNotification> notifier;

    InPlacePasteService(
            final PluginContext context,
            final PluginLocalization i18n,
            final PluginLogger logger,
            final Consumer<StatusNotification> notifier) {
        this.context = Objects.requireNonNull(context, "context");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.notifier = Objects.requireNonNull(notifier, "notifier");
    }

    /** Executes the action for one context-menu selection; safe to call on the UI thread. */
    void run(final ContextMenuSelection selection) {
        Objects.requireNonNull(selection, "selection");
        if (selection.items().isEmpty()) {
            notify("WARNING", i18n.text("status.noSelection"));
            return;
        }
        if (context.cubism().activeModel().isEmpty()) {
            notify("WARNING", i18n.text("status.noModel"));
            return;
        }
        final List<String> selectedIds =
                selection.items().stream().map(ContextMenuSelection.Item::id).toList();
        try {
            final PaletteTree before = readPalette(selection.documentId());
            final InPlacePlacementPlanner.Outcome validation = InPlacePlacementPlanner.resolve(before, selectedIds);
            if (validation instanceof InPlacePlacementPlanner.Rejected rejected) {
                notify("WARNING", rejectionMessage(rejected));
                return;
            }

            final EditorCommandService commands = context.services().require(EditorCommandService.class);
            requireExecuted(commands.execute(EditorCommand.COPY), "status.copyFailed");
            requireExecuted(commands.execute(EditorCommand.PASTE), "status.pasteFailed");

            final PaletteTree after = readPalette(selection.documentId());
            final InPlacePlacementPlanner.Outcome outcome = InPlacePlacementPlanner.plan(before, selectedIds, after);
            if (outcome instanceof InPlacePlacementPlanner.Rejected rejected) {
                notify("WARNING", rejectionMessage(rejected));
                return;
            }
            final InPlacePlacementPlanner.Planned planned = (InPlacePlacementPlanner.Planned) outcome;
            if (planned.plan().isEmpty()) {
                notify("WARNING", i18n.text("status.noCopies"));
                return;
            }
            apply(planned.plan(), after);
            if (!planned.warnings().isEmpty()) {
                logger.info("Paste in Place renamed copies: " + String.join("; ", planned.warnings()));
            }
            notify("INFO", i18n.format("status.done", planned.plan().moves().size()));
        } catch (final dev.turboism.sdk.cubism.CubismServiceException failure) {
            logger.warn("Paste in Place could not read the palette: " + failure.getMessage());
            notify("ERROR", i18n.format("status.failed", failure.getMessage()));
        } catch (final RuntimeException failure) {
            logger.warn("Paste in Place failed: " + failure);
            notify("ERROR", i18n.format("status.failed", failure.getMessage()));
        }
    }

    private PaletteTree readPalette(final String documentId) throws EditSessionException {
        final EditSession session =
                context.cubism().edit().open(context, new DocumentId(documentId), EditSessionOptions.silentDialog());
        try {
            return PaletteTree.of(session.partObjects().partStructure());
        } finally {
            session.cancel();
        }
    }

    private void apply(final PlacementPlan plan, final PaletteTree after) {
        final ModelObjectService objects = context.modelObjects();
        final AuthoringTransactionResult<Void> result = context.cubism()
                .authoringTransactions()
                .execute(AuthoringTransactionOptions.of(i18n.text("transaction.label")), () -> {
                    for (final PlacementPlan.Move move : plan.moves()) {
                        objects.reparent(
                                reference(after, move.objectId()), reference(after, move.parentId()), move.index());
                    }
                    return null;
                });
        if (result.outcome() != AuthoringTransactionOutcome.COMMITTED
                && result.outcome() != AuthoringTransactionOutcome.NO_CHANGE) {
            throw new IllegalStateException(
                    result.diagnosticId().orElse(result.outcome().name()));
        }
    }

    private static ModelObjectReference reference(final PaletteTree after, final String id) {
        final PaletteTree.Node node =
                after.node(id).orElseThrow(() -> new IllegalArgumentException("Palette object is absent: " + id));
        final ModelObjectKind kind = toModelKind(node.kind());
        if (kind == null) {
            throw new IllegalArgumentException("Palette object cannot be repositioned: " + node.name());
        }
        return new ModelObjectReference(kind, id);
    }

    private static ModelObjectKind toModelKind(final EditObjectKind kind) {
        return switch (kind) {
            case PART -> ModelObjectKind.PART;
            case ART_MESH -> ModelObjectKind.ART_MESH;
            case WARP_DEFORMER -> ModelObjectKind.WARP_DEFORMER;
            case ROTATION_DEFORMER -> ModelObjectKind.ROTATION_DEFORMER;
            case ART_PATH, GLUE -> null;
        };
    }

    private void requireExecuted(final EditorCommandResult result, final String failureKey) {
        if (!result.executed()) {
            throw new IllegalStateException(i18n.text(failureKey) + " (" + result.status() + ")");
        }
    }

    private String rejectionMessage(final InPlacePlacementPlanner.Rejected rejected) {
        return switch (rejected.code()) {
            case "empty-selection", "unknown-selection" -> i18n.text("status.noSelection");
            case "nested-selection" -> i18n.text("status.nested");
            case "unsupported-kind", "root-selection" -> i18n.format("status.unsupported", rejected.detail());
            case "copy-count", "copy-kind", "detached-copy", "missing-source", "root-parent" ->
                i18n.text("status.mismatch");
            default -> i18n.format("status.failed", rejected.detail());
        };
    }

    private void notify(final String severity, final String message) {
        notifier.accept(new StatusNotification(STATUS_ID, severity, message));
    }

    /** Builds the notifier the plugin wires to the host UI capability service. */
    static Consumer<StatusNotification> hostNotifier(final PluginContext context) {
        return notification -> {
            try {
                final UiHostCapabilityService ui = context.services().require(UiHostCapabilityService.class);
                if (ui.isAvailable()) {
                    ui.notifyStatus(notification);
                }
            } catch (final RuntimeException ignored) {
                // Status feedback is non-fatal.
            }
        };
    }
}

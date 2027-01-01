package dev.turboism.plugin.parameter;

import dev.turboism.plugin.parameter.service.ParameterCsvService;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterBindingTransferPlan;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import java.util.function.Consumer;

/**
 * Official SDK-only plugin for native parameter CSV template export/import and typed batch
 * parameter-binding workflows.
 */
public final class ParameterPlugin implements CubismPlugin {

    /** Invert bindings action id. */
    public static final String INVERT_BINDINGS_ACTION_ID = "parameter.bindings.invert";
    /** Transfer bindings action id. */
    public static final String TRANSFER_BINDINGS_ACTION_ID = "parameter.bindings.transfer";

    private static final String TRANSFER_PARAMETER_CONTEXT_MENU_ID = "parameter.bindings.transfer.parameter";
    private static final String TRANSFER_DEFORMER_CONTEXT_MENU_ID = "parameter.bindings.transfer.deformer";
    private static final String TRANSFER_PART_CONTEXT_MENU_ID = "parameter.bindings.transfer.part";

    private final ParameterCsvService.CsvContentProvider legacyCsvContentProvider;
    private PluginContext context;
    private PluginLogger logger;
    private ParameterCsvService csvService;
    private PluginLocalization localization;

    /** Creates a new {@code ParameterPlugin} instance wired for native 11-column CSV workflows. */
    public ParameterPlugin() {
        this.legacyCsvContentProvider = null;
    }

    /**
     * Creates a new {@code ParameterPlugin} instance backed by a legacy 2-column
     * {@link ParameterCsvService.CsvContentProvider}.
     *
     * @param csvContentProvider the legacy 2-column csv content provider
     */
    public ParameterPlugin(final ParameterCsvService.CsvContentProvider csvContentProvider) {
        this.legacyCsvContentProvider = java.util.Objects.requireNonNull(csvContentProvider, "csvContentProvider");
    }

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.localization = localization(context);
        final UiHostCapabilityService uiHost = context.services().require(UiHostCapabilityService.class);
        if (legacyCsvContentProvider != null) {
            this.csvService = new ParameterCsvService(context.cubism(), context, uiHost, legacyCsvContentProvider);
        } else {
            final UserFileAccessService userFiles =
                    context.services().find(UserFileAccessService.class).orElseGet(context::userFiles);
            final EditorCommandService editorCommands =
                    context.services().find(EditorCommandService.class).orElse(EditorCommandService.unavailable());
            this.csvService = new ParameterCsvService(
                    context.cubism(), context, uiHost, userFiles, editorCommands, this.localization);
        }
        logger.info("ParameterPlugin initialized");
    }

    @Override
    public void enable() {
        try {
            registerAction(
                    ParameterCsvService.EXPORT_ACTION_ID,
                    text("parameter.csv.export"),
                    ignored -> csvService.exportCsv());
            registerAction(
                    ParameterCsvService.IMPORT_ACTION_ID,
                    text("parameter.csv.import"),
                    ignored -> csvService.importCsv());
            registerAction(
                    INVERT_BINDINGS_ACTION_ID, text("parameter.bindings.invert"), ignored -> invertSelectedBindings());
            registerAction(
                    TRANSFER_BINDINGS_ACTION_ID,
                    text("parameter.bindings.transfer"),
                    actionContext -> transferSelectedBindings(
                            actionContext.contextMenuSelection().orElse(null)));
            registerMenu(
                    text("parameter.menu") + "/" + text("parameter.bindings.invert"), INVERT_BINDINGS_ACTION_ID, 100);
            registerMenu(
                    text("parameter.menu") + "/" + text("parameter.bindings.transfer"),
                    TRANSFER_BINDINGS_ACTION_ID,
                    110);
            registerMenu(
                    text("parameter.menu") + "/" + text("parameter.csv.export"),
                    ParameterCsvService.EXPORT_ACTION_ID,
                    120);
            registerMenu(
                    text("parameter.menu") + "/" + text("parameter.csv.import"),
                    ParameterCsvService.IMPORT_ACTION_ID,
                    130);
            registerContextMenu(
                    TRANSFER_PARAMETER_CONTEXT_MENU_ID,
                    text("parameter.bindings.transfer"),
                    ContextMenuRegistry.Location.PARAMETER_TAB,
                    java.util.Set.of(ContextMenuRegistry.ObjectKind.PARAMETER),
                    110);
            registerContextMenu(
                    TRANSFER_DEFORMER_CONTEXT_MENU_ID,
                    text("parameter.bindings.transfer"),
                    ContextMenuRegistry.Location.DEFORMER_TAB,
                    java.util.Set.of(
                            ContextMenuRegistry.ObjectKind.ART_MESH,
                            ContextMenuRegistry.ObjectKind.WARP_DEFORMER,
                            ContextMenuRegistry.ObjectKind.ROTATION_DEFORMER),
                    110);
            registerContextMenu(
                    TRANSFER_PART_CONTEXT_MENU_ID,
                    text("parameter.bindings.transfer"),
                    ContextMenuRegistry.Location.PART_TAB,
                    java.util.Set.of(
                            ContextMenuRegistry.ObjectKind.ART_MESH,
                            ContextMenuRegistry.ObjectKind.WARP_DEFORMER,
                            ContextMenuRegistry.ObjectKind.ROTATION_DEFORMER),
                    110);
        } catch (RuntimeException failure) {
            closeDisposableScopeQuietly();
            throw failure;
        }
        logger.info("ParameterPlugin enabled: parameter CSV export/import actions enrolled in disposable scope");
    }

    @Override
    public void disable() {
        if (csvService != null) {
            csvService.closeActiveImportHandles();
        }
        logger.info("ParameterPlugin disabled");
    }

    @Override
    public void shutdown() {
        logger.info("ParameterPlugin shutdown");
    }

    private void registerAction(
            final String id, final String label, final Consumer<ActionRegistry.ActionContext> handler) {
        final Registration registration = context.actions().register(id, new ActionRegistry.Action() {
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
                return handler;
            }
        });
        context.disposableScope().register(registration);
    }

    private void registerContextMenu(
            final String id,
            final String label,
            final ContextMenuRegistry.Location location,
            final java.util.Set<ContextMenuRegistry.ObjectKind> objectKinds,
            final int priority) {
        context.disposableScope()
                .register(context.services()
                        .require(ContextMenuRegistry.class)
                        .contribute(new ContextMenuRegistry.ContextMenuContribution(
                                id, TRANSFER_BINDINGS_ACTION_ID, label, null, location, objectKinds, priority)));
    }

    private void registerMenu(final String path, final String actionId, final int order) {
        context.disposableScope().register(context.menus().contribute(new MenuRegistry.MenuContribution() {
            @Override
            public String menuPath() {
                return path;
            }

            @Override
            public String actionId() {
                return actionId;
            }

            @Override
            public int order() {
                return order;
            }
        }));
    }

    private String text(final String key) {
        return localization.text(key);
    }

    private void invertSelectedBindings() {
        final var model = context.cubism().model().active();
        final var snapshot = context.cubism().runtime().selection();
        model.parameterBindingBatch().invert(selectedTargets(model, snapshot, null));
    }

    private void transferSelectedBindings() {
        transferSelectedBindings(null);
    }

    private void transferSelectedBindings(final ContextMenuSelection contextMenuSelection) {
        final var model = context.cubism().model().active();
        final var snapshot = context.cubism().runtime().selection();
        final ParameterId source = resolveSourceParameter(snapshot, contextMenuSelection);
        final ParameterId destination = resolveDestinationParameter(source, model, snapshot, contextMenuSelection);
        if (contextMenuSelection != null
                && !context.services()
                        .require(UiHostCapabilityService.class)
                        .confirmDialog(new DialogRequest(
                                "parameter.bindings.transfer.confirm",
                                text("parameter.bindings.transfer"),
                                localization.format(
                                        "parameter.bindings.transfer.confirm", source.value(), destination.value())))) {
            return;
        }
        final boolean invert = contextMenuSelection == null
                || context.services()
                        .require(UiHostCapabilityService.class)
                        .confirmDialog(new DialogRequest(
                                "parameter.bindings.transfer.invert.confirm",
                                text("parameter.bindings.transfer"),
                                text("parameter.bindings.transfer.invert.confirm")));
        model.parameterBindingBatch()
                .transfer(new ParameterBindingTransferPlan(
                        source, destination, selectedTargets(model, snapshot, contextMenuSelection), invert));
    }

    private static ParameterId resolveSourceParameter(
            final dev.turboism.sdk.cubism.SelectionSnapshot snapshot, final ContextMenuSelection contextMenuSelection) {
        if (contextMenuSelection != null
                && contextMenuSelection.location() == ContextMenuRegistry.Location.PARAMETER_TAB) {
            final String id = contextMenuSelection.items().stream()
                    .filter(item -> item.kind() == ContextMenuRegistry.ObjectKind.PARAMETER)
                    .map(ContextMenuSelection.Item::id)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("A source parameter must be selected."));
            return new ParameterId(id);
        }
        return new ParameterId(snapshot.activeParameterId()
                .orElseThrow(() -> new IllegalStateException("A source parameter must be active.")));
    }

    private static ParameterId resolveDestinationParameter(
            final ParameterId source,
            final dev.turboism.sdk.cubism.model.CubismModel model,
            final dev.turboism.sdk.cubism.SelectionSnapshot snapshot,
            final ContextMenuSelection contextMenuSelection) {
        if (contextMenuSelection != null
                && contextMenuSelection.location() == ContextMenuRegistry.Location.PARAMETER_TAB) {
            final String destination = contextMenuSelection.items().stream()
                    .filter(item -> item.kind() == ContextMenuRegistry.ObjectKind.PARAMETER)
                    .map(ContextMenuSelection.Item::id)
                    .filter(id -> !id.equals(source.value()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("A destination parameter must be selected."));
            return new ParameterId(destination);
        }
        final var parameterIds = model.parameters().all().stream()
                .map(parameter -> parameter.id().value())
                .toList();
        final String destination = snapshot.selectedObjectIds().stream()
                .map(ParameterPlugin::parameterIdText)
                .filter(java.util.Objects::nonNull)
                .filter(parameterIds::contains)
                .filter(id -> !id.equals(source.value()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("A destination parameter must be selected."));
        return new ParameterId(destination);
    }

    private static String parameterIdText(final String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        return id.startsWith("parameter:") ? id.substring("parameter:".length()) : id;
    }

    private static java.util.List<ParameterBindingTarget> selectedTargets(
            final dev.turboism.sdk.cubism.model.CubismModel model,
            final dev.turboism.sdk.cubism.SelectionSnapshot snapshot,
            final ContextMenuSelection contextMenuSelection) {
        final java.util.ArrayList<ParameterBindingTarget> targets = new java.util.ArrayList<>();
        if (contextMenuSelection != null) {
            for (ContextMenuSelection.Item item : contextMenuSelection.items()) {
                switch (item.kind()) {
                    case ART_MESH -> targets.add(ParameterBindingTarget.artMesh(new ArtMeshId(item.id())));
                    case WARP_DEFORMER -> targets.add(ParameterBindingTarget.warpDeformer(new DeformerId(item.id())));
                    case ROTATION_DEFORMER ->
                        targets.add(ParameterBindingTarget.rotationDeformer(new DeformerId(item.id())));
                    default -> {}
                }
            }
        }
        if (targets.isEmpty()) {
            snapshot.activeArtMeshId().ifPresent(id -> targets.add(ParameterBindingTarget.artMesh(new ArtMeshId(id))));
            snapshot.activeDeformerId().ifPresent(id -> {
                final DeformerId deformerId = new DeformerId(id);
                final boolean warp = model.warpDeformers().all().stream()
                        .anyMatch(value -> value.id().equals(deformerId));
                final boolean rotation = model.rotationDeformers().all().stream()
                        .anyMatch(value -> value.id().equals(deformerId));
                if (warp == rotation) {
                    throw new IllegalStateException("The selected deformer family is unavailable or ambiguous.");
                }
                targets.add(
                        warp
                                ? ParameterBindingTarget.warpDeformer(deformerId)
                                : ParameterBindingTarget.rotationDeformer(deformerId));
            });
        }
        if (targets.isEmpty()) {
            throw new IllegalStateException("An ArtMesh or Deformer target must be active.");
        }
        return targets.stream().distinct().toList();
    }

    private void closeDisposableScopeQuietly() {
        try {
            context.disposableScope().close();
        } catch (Exception closeFailure) {
            logger.warn(localization.format("parameter.enable.rollback-failed", closeFailure.getMessage()));
        }
    }

    private static PluginLocalization localization(final PluginContext context) {
        final PluginLocalization service = context.localization();
        if (service.isAvailable()) {
            return service;
        }
        return new PluginLocalization() {
            @Override
            public java.util.Locale locale() {
                return java.util.Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return switch (key) {
                    case "parameter.csv.export" -> "Export Parameters CSV";
                    case "parameter.csv.import" -> "Import Parameters CSV";
                    case "parameter.csv.dialog.cancel" -> "Cancel";
                    case "parameter.csv.encoding.label" -> "CSV Encoding";
                    case "parameter.csv.export.accept" -> "Choose File & Export";
                    case "parameter.csv.export.cancelled" -> "Parameter CSV export was cancelled.";
                    case "parameter.csv.export.chooser.title" -> "Export Parameters CSV";
                    case "parameter.csv.export.completed" -> "Exported {0} parameter(s) and {1} group(s) to CSV.";
                    case "parameter.csv.export.completed.template" ->
                        "Exported template CSV (empty GUIDs) with {0} parameter(s) and {1} group(s).";
                    case "parameter.csv.export.failed" -> "Parameter CSV export failed: {0}";
                    case "parameter.csv.export.mode.label" -> "Export Mode";
                    case "parameter.csv.export.mode.standard" -> "Standard (keep GUIDs)";
                    case "parameter.csv.export.mode.template" -> "Reusable Template (clear GUIDs)";
                    case "parameter.csv.export.no-model" -> "Open a Cubism model before exporting parameters CSV.";
                    case "parameter.csv.export.options.title" -> "Export Parameters CSV";
                    case "parameter.csv.export.unavailable" -> "Parameter CSV export is unavailable in this session.";
                    case "parameter.csv.import.accept" -> "Review Impact & Continue";
                    case "parameter.csv.import.cancelled" -> "Parameter CSV import was cancelled.";
                    case "parameter.csv.import.chooser.title" -> "Import Parameters CSV";
                    case "parameter.csv.import.completed" -> "Imported {0} parameter(s) and {1} group(s) from CSV.";
                    case "parameter.csv.import.confirm.body.incremental" ->
                        "Import {0} parameter(s) and {1} group(s) into the active model ({2} existing parameter(s): {3} added, {4} updated, {5} conflict(s))? {6} binding(s) across {7} parameter(s) may be affected.";
                    case "parameter.csv.import.confirm.body.replace" ->
                        "Replace existing parameters in one Undo step? This removes {0} parameter(s) and {1} non-root group(s), imports {2} parameter(s) and {3} group(s), and affects {4} binding(s) across {5} parameter(s) ({6} conflict(s)).";
                    case "parameter.csv.import.confirm.title" -> "Confirm Parameter CSV Import";
                    case "parameter.csv.import.failed" -> "Parameter CSV import failed: {0}";
                    case "parameter.csv.import.mode.incremental" -> "Merge / Update Existing";
                    case "parameter.csv.import.mode.label" -> "Import Mode";
                    case "parameter.csv.import.mode.replace" -> "Replace Existing Parameters (Single Undo)";
                    case "parameter.csv.import.no-model" -> "Open a Cubism model before importing parameters CSV.";
                    case "parameter.csv.import.options.title" -> "Import Parameters CSV";
                    case "parameter.csv.import.unavailable" -> "Parameter CSV import is unavailable in this session.";
                    case "parameter.bindings.invert" -> "Invert Bindings";
                    case "parameter.bindings.transfer" -> "Transfer Bindings";
                    case "parameter.menu" -> "Parameter Tools";
                    case "parameter.bindings.transfer.confirm" -> "Transfer selected object bindings from {0} to {1}?";
                    case "parameter.bindings.transfer.invert.confirm" -> "Invert the transferred bindings?";
                    default -> key;
                };
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return java.text.MessageFormat.format(text(key), arguments);
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
    }
}

package dev.turboism.plugin.mirrorrelation.ui;

import dev.turboism.plugin.mirrorrelation.domain.MirrorRelationPersistenceCoordinator;
import dev.turboism.plugin.mirrorrelation.service.MirrorRelationModelHelper;
import dev.turboism.plugin.mirrorrelation.service.MirrorRelationModelHelper.ActiveRelation;
import dev.turboism.plugin.mirrorrelation.service.MirrorRelationModelHelper.TopologyPrecheck;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/** Coordinates modal dialog workflows (duplicate, link, edit, and warning prompts) for mirror relations. */
public final class MirrorRelationDialogCoordinator {

    /** Callbacks into plugin state and services needed by dialog workflows. */
    public interface Host {
        /**
         * Ensures required plugin services are initialized and available.
         *
         * @return {@code true} if services are ready to use
         */
        boolean ensureServicesReady();

        /**
         * Resolves the model GUID for the given context menu selection.
         *
         * @param selection context menu selection
         * @return model GUID, or {@code null} if unavailable
         */
        String resolveModelGuid(ContextMenuSelection selection);

        /**
         * Returns the currently active Cubism model, if any.
         *
         * @return active model, or {@code null} when no model is open
         */
        CubismModel activeModelOrNull();

        /**
         * Returns the mirror relation service.
         *
         * @return object mirror relation service
         */
        ObjectMirrorRelationService mirrorService();

        /**
         * Returns the plugin localization bundle.
         *
         * @return localization helper
         */
        PluginLocalization i18n();

        /**
         * Returns the relation persistence coordinator.
         *
         * @return persistence coordinator
         */
        MirrorRelationPersistenceCoordinator persistence();

        /**
         * Finds an existing active relation that conflicts with the given endpoints.
         *
         * @param modelGuid model identifier
         * @param firstGuid first endpoint GUID
         * @param secondGuid optional second endpoint GUID
         * @return conflicting active relation, or {@code null} if none
         */
        ActiveRelation findConflictingRelation(String modelGuid, String firstGuid, String secondGuid);

        /**
         * Looks up an active relation by model and relation identifier.
         *
         * @param modelGuid model identifier
         * @param relationId relation identifier
         * @return matching active relation, or {@code null} if not found
         */
        ActiveRelation findActive(String modelGuid, String relationId);

        /**
         * Activates a newly created relation and persists it.
         *
         * @param def relation definition to activate and store
         */
        void activateAndStore(MirrorRelationDefinition def);

        /**
         * Inserts or updates the Parts tree node for the given active relation.
         *
         * @param active active relation state
         */
        void upsertPartsTreeNode(ActiveRelation active);

        /**
         * Publishes a status notification to the editor UI.
         *
         * @param severity severity level label
         * @param message localized status message
         */
        void notifyStatus(String severity, String message);
    }

    private final Host host;
    private final AtomicBoolean conflictDialogVisible = new AtomicBoolean();

    /**
     * Creates a dialog coordinator backed by the given host callbacks.
     *
     * @param host callbacks into plugin state and services
     */
    public MirrorRelationDialogCoordinator(final Host host) {
        this.host = host;
    }

    /**
     * Opens the duplicate-and-link modal dialog for a single selected object.
     *
     * @param selection context menu selection containing the source object
     */
    public void openDuplicateDialog(final ContextMenuSelection selection) {
        if (!host.ensureServicesReady()) {
            return;
        }
        final PluginLocalization i18n = host.i18n();
        final ObjectMirrorRelationService mirrorService = host.mirrorService();
        final MirrorRelationPersistenceCoordinator persistence = host.persistence();
        final String modelGuid = host.resolveModelGuid(selection);
        if (modelGuid == null || selection.items().size() != 1) {
            host.notifyStatus("WARNING", i18n.text("status.noModel"));
            return;
        }
        final ContextMenuSelection.Item item = selection.items().get(0);
        final MirrorObjectKind kind = MirrorRelationModelHelper.toMirrorKind(item.kind());
        if (kind == null) {
            return;
        }
        final MirrorRelationTarget left = mirrorService.resolveTarget(modelGuid, kind, item.id());
        if (left == null) {
            return;
        }
        final ActiveRelation existing = host.findConflictingRelation(modelGuid, left.objectGuid(), null);
        if (existing != null) {
            showDuplicateRelationWarning(existing.definition);
            return;
        }
        final var boundParams = mirrorService.inspectBoundParameters(modelGuid, kind, left.objectGuid());
        final var allParams = mirrorService.listModelParameters(modelGuid);
        final var partOptions = collectPartOptions();
        final Optional<PartId> defaultPartId = resolveDefaultParentPartId(kind, left, null, partOptions);

        final MirrorRelationDialog dialog = new MirrorRelationDialog(
                MirrorRelationDialog.Mode.DUPLICATE_AND_LINK,
                i18n,
                kind,
                left,
                null,
                boundParams,
                allParams,
                partOptions,
                defaultPartId,
                persistence.lastPreferredAxis(),
                null,
                null);
        dialog.showModal().ifPresent(result -> {
            persistence.rememberAxisPreference(result.axis());
            final DuplicateMirroredResult dup = mirrorService.duplicateMirrored(new DuplicateMirroredRequest(
                    modelGuid,
                    kind,
                    left.objectGuid(),
                    result.mirroredObjectName(),
                    result.parentPartId(),
                    result.axis(),
                    result.parameterRules(),
                    result.channels()));
            if (!dup.succeeded()) {
                host.notifyStatus("ERROR", i18n.format("status.syncFailed", dup.message()));
                return;
            }
            final MirrorAxisSpec relationAxis = MirrorRelationModelHelper.normalizeLinkAxis(result.axis());
            persistence.rememberAxisPreference(relationAxis);
            final MirrorRelationDefinition def = new MirrorRelationDefinition(
                    UUID.randomUUID().toString(),
                    modelGuid,
                    result.displayName(),
                    kind,
                    left.objectGuid(),
                    dup.createdGuid(),
                    left.objectId(),
                    dup.createdId(),
                    result.parentPartId(),
                    relationAxis,
                    dup.vertexMapAtoB(),
                    dup.resolvedParameterRules(),
                    result.defaultParamPolicy(),
                    false,
                    result.channels(),
                    true);
            host.activateAndStore(def);
            host.notifyStatus("INFO", i18n.format("status.created", def.displayName()));
        });
    }

    /**
     * Opens the link-existing modal dialog for two selected objects of the same kind.
     *
     * @param selection context menu selection containing the two objects to link
     */
    public void openLinkExistingDialog(final ContextMenuSelection selection) {
        if (!host.ensureServicesReady()) {
            return;
        }
        final PluginLocalization i18n = host.i18n();
        final ObjectMirrorRelationService mirrorService = host.mirrorService();
        final MirrorRelationPersistenceCoordinator persistence = host.persistence();
        final String modelGuid = host.resolveModelGuid(selection);
        if (modelGuid == null || selection.items().size() != 2) {
            host.notifyStatus("WARNING", i18n.text("status.noModel"));
            return;
        }
        final MirrorObjectKind kind =
                MirrorRelationModelHelper.toMirrorKind(selection.items().get(0).kind());
        final MirrorObjectKind kind2 =
                MirrorRelationModelHelper.toMirrorKind(selection.items().get(1).kind());
        if (kind == null || kind != kind2) {
            return;
        }
        final MirrorRelationTarget left = mirrorService.resolveTarget(
                modelGuid, kind, selection.items().get(0).id());
        final MirrorRelationTarget right = mirrorService.resolveTarget(
                modelGuid, kind, selection.items().get(1).id());
        if (left == null || right == null) {
            return;
        }
        final ActiveRelation existing = host.findConflictingRelation(modelGuid, left.objectGuid(), right.objectGuid());
        if (existing != null) {
            showDuplicateRelationWarning(existing.definition);
            return;
        }
        final TopologyPrecheck precheck = MirrorRelationModelHelper.precheckLinkTopology(
                mirrorService, persistence.lastPreferredAxis(), modelGuid, left, right);
        if (!precheck.result().compatible()) {
            showTopologyCheckFailedDialog(precheck.result());
            return;
        }
        final var boundParams = mirrorService.inspectBoundParameters(modelGuid, kind, left.objectGuid());
        final var allParams = mirrorService.listModelParameters(modelGuid);
        final var partOptions = collectPartOptions();
        final Optional<PartId> defaultPartId = resolveDefaultParentPartId(kind, left, right, partOptions);

        final MirrorRelationDialog dialog = new MirrorRelationDialog(
                MirrorRelationDialog.Mode.LINK_EXISTING,
                i18n,
                kind,
                left,
                right,
                boundParams,
                allParams,
                partOptions,
                defaultPartId,
                precheck.axis(),
                null,
                axis -> mirrorService.validateTopology(modelGuid, left, right, axis));
        dialog.showModal().ifPresent(result -> {
            persistence.rememberAxisPreference(result.axis());
            MirrorRelationDefinition def = new MirrorRelationDefinition(
                    UUID.randomUUID().toString(),
                    modelGuid,
                    result.displayName(),
                    kind,
                    left.objectGuid(),
                    right.objectGuid(),
                    left.objectId(),
                    right.objectId(),
                    result.parentPartId(),
                    result.axis(),
                    result.verifiedVertexMap(),
                    result.parameterRules(),
                    result.defaultParamPolicy(),
                    false,
                    result.channels(),
                    true);
            if (result.initialSyncDirection().isPresent()) {
                final MirrorSyncResult sync =
                        mirrorService.syncNow(def, result.initialSyncDirection().get());
                if (sync.succeeded() && !sync.updatedRules().isEmpty()) {
                    def = def.withParameterRules(sync.updatedRules());
                }
            }
            host.activateAndStore(def);
            host.notifyStatus("INFO", i18n.format("status.created", def.displayName()));
        });
    }

    /**
     * Opens the edit modal dialog for an existing mirror relation.
     *
     * @param modelGuid model identifier
     * @param relationId relation identifier
     */
    public void openEditDialog(final String modelGuid, final String relationId) {
        if (!host.ensureServicesReady()) {
            return;
        }
        final ActiveRelation active = host.findActive(modelGuid, relationId);
        if (active == null) {
            return;
        }
        final PluginLocalization i18n = host.i18n();
        final ObjectMirrorRelationService mirrorService = host.mirrorService();
        final MirrorRelationPersistenceCoordinator persistence = host.persistence();
        final MirrorRelationDefinition existing = active.definition;
        final MirrorRelationTarget left = MirrorRelationModelHelper.resolveTargetOrPlaceholder(
                mirrorService, modelGuid, existing.kind(), existing.leftGuid(), existing.leftId());
        final MirrorRelationTarget right = MirrorRelationModelHelper.resolveTargetOrPlaceholder(
                mirrorService, modelGuid, existing.kind(), existing.rightGuid(), existing.rightId());
        final var boundParams = mirrorService.inspectBoundParameters(modelGuid, existing.kind(), existing.leftGuid());
        final var allParams = mirrorService.listModelParameters(modelGuid);
        final var partOptions = collectPartOptions();

        final MirrorRelationDialog dialog = new MirrorRelationDialog(
                MirrorRelationDialog.Mode.EDIT_EXISTING,
                i18n,
                existing.kind(),
                left,
                right,
                boundParams,
                allParams,
                partOptions,
                existing.parentPartId(),
                existing.axis(),
                existing,
                axis -> mirrorService.validateTopology(modelGuid, left, right, axis));
        dialog.showModal().ifPresent(result -> {
            persistence.rememberAxisPreference(result.axis());
            final MirrorRelationDefinition updated = new MirrorRelationDefinition(
                    existing.relationId(),
                    existing.modelGuid(),
                    result.displayName(),
                    existing.kind(),
                    existing.leftGuid(),
                    existing.rightGuid(),
                    existing.leftId(),
                    existing.rightId(),
                    result.parentPartId(),
                    result.axis(),
                    result.verifiedVertexMap().isEmpty() ? existing.vertexMapAtoB() : result.verifiedVertexMap(),
                    result.parameterRules(),
                    result.defaultParamPolicy(),
                    existing.defaultInvertNewParams(),
                    result.channels(),
                    result.enabled());
            active.definition = updated;
            active.health = updated.enabled() ? MirrorRelationHealthStatus.HEALTHY : MirrorRelationHealthStatus.PAUSED;
            mirrorService.updateRelation(updated);
            host.upsertPartsTreeNode(active);
            host.notifyStatus("INFO", i18n.format("status.updated", updated.displayName()));
        });
    }

    /**
     * Displays a warning when an endpoint already belongs to an active mirror relation.
     *
     * @param existing conflicting relation definition
     */
    public void showDuplicateRelationWarning(final MirrorRelationDefinition existing) {
        final PluginLocalization i18n = host.i18n();
        final String message = i18n.format("duplicate.message", existing.displayName());
        host.notifyStatus("WARNING", message);
        JOptionPane.showMessageDialog(
                TurboismWindowFactory.editorOwner(),
                message,
                i18n.text("duplicate.title"),
                JOptionPane.WARNING_MESSAGE);
    }

    /**
     * Displays an error dialog explaining why topology validation failed.
     *
     * @param result failed topology check result
     */
    public void showTopologyCheckFailedDialog(final TopologyCheckResult result) {
        final PluginLocalization i18n = host.i18n();
        final String summary = i18n.format("topology.failed", result.summary());
        final String detail = result.details();
        final String message = (detail == null || detail.isBlank()) ? summary : summary + "\n\n" + detail;
        host.notifyStatus("WARNING", summary);
        JOptionPane.showMessageDialog(
                TurboismWindowFactory.editorOwner(), message, i18n.text("topology.title"), JOptionPane.ERROR_MESSAGE);
    }

    /**
     * Displays a warning dialog when a mirror sync conflict is reported.
     *
     * @param event conflict event describing the affected endpoints
     */
    public void showConflictDialog(final MirrorConflictEvent event) {
        if (!conflictDialogVisible.compareAndSet(false, true)) {
            return;
        }
        final PluginLocalization i18n = host.i18n();
        SwingUtilities.invokeLater(() -> {
            try {
                JOptionPane.showMessageDialog(
                        TurboismWindowFactory.editorOwner(),
                        i18n.format("conflict.message", event.leftName(), event.rightName()),
                        i18n.text("conflict.title"),
                        JOptionPane.WARNING_MESSAGE);
            } finally {
                conflictDialogVisible.set(false);
            }
        });
    }

    private Optional<PartId> resolveDefaultParentPartId(
            final MirrorObjectKind kind,
            final MirrorRelationTarget left,
            final MirrorRelationTarget right,
            final List<MirrorRelationDialog.PartOption> partOptions) {
        final CubismModel model = host.activeModelOrNull();
        if (model == null) {
            return Optional.empty();
        }
        final Set<PartId> validPartIds = new HashSet<>();
        for (final MirrorRelationDialog.PartOption option : partOptions) {
            option.partId().ifPresent(validPartIds::add);
        }
        final Optional<PartId> partA = MirrorRelationModelHelper.resolveObjectParentPartId(model, kind, left);
        final Optional<PartId> partB = MirrorRelationModelHelper.resolveObjectParentPartId(model, kind, right);
        return MirrorRelationModelHelper.selectNearestParentPart(partA, partB, validPartIds);
    }

    private List<MirrorRelationDialog.PartOption> collectPartOptions() {
        final List<MirrorRelationDialog.PartOption> options = new ArrayList<>();
        options.add(new MirrorRelationDialog.PartOption(
                Optional.empty(), host.i18n().text("dialog.targetPart.root")));
        final CubismModel model = host.activeModelOrNull();
        if (model != null) {
            try {
                for (final Part part : model.parts().all()) {
                    options.add(new MirrorRelationDialog.PartOption(
                            Optional.of(part.id()),
                            part.name() + " (" + part.id().value() + ")"));
                }
            } catch (final RuntimeException ignored) {
                // Fall back to root Part only when model Parts enumeration is unavailable.
            }
        }
        return options;
    }
}

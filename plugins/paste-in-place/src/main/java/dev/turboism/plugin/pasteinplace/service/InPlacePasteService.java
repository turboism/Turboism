package dev.turboism.plugin.pasteinplace.service;

import dev.turboism.plugin.pasteinplace.model.InPlacePlacementPlanner;
import dev.turboism.plugin.pasteinplace.model.PaletteTree;
import dev.turboism.plugin.pasteinplace.model.PlacementPlan;
import dev.turboism.plugin.pasteinplace.model.TargetDialogPrompt;
import dev.turboism.plugin.pasteinplace.model.TargetMatcher;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.context.ContextMenuSelection;
import dev.turboism.sdk.ui.resource.UiResourceService;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Runs one structure-preserving duplicate: native copy/paste, then reposition every copy. */
public class InPlacePasteService {

    private static final String STATUS_ID = "paste-in-place.status";
    private static final String PASTE_IN_PLACE_TRANSACTION_LABEL = "Turboism: Paste in Place";
    private static final String PASTE_TO_TARGETS_TRANSACTION_LABEL = "Turboism: Paste to Targets";
    /** Minimum number of selected objects required to intercept native Copy/Paste. */
    public static final int MIN_NATIVE_INTERCEPT_SELECTION = 2;

    /**
     * Captured source selection for a native multi-selection copy inside one document.
     *
     * @param documentId active document identifier
     * @param selectedIds selected source object identifiers
     * @param sourceDeformers parent deformer per source object
     */
    public record CopySnapshot(
            String documentId, List<String> selectedIds, Map<String, Optional<DeformerId>> sourceDeformers) {
        /**
         * Validates and defensively copies snapshot fields.
         *
         * @param documentId active document identifier
         * @param selectedIds selected source object identifiers
         * @param sourceDeformers parent deformer per source object
         */
        public CopySnapshot {
            Objects.requireNonNull(documentId, "documentId");
            selectedIds = List.copyOf(Objects.requireNonNull(selectedIds, "selectedIds"));
            sourceDeformers = Map.copyOf(Objects.requireNonNull(sourceDeformers, "sourceDeformers"));
        }

        /**
         * Returns whether native paste in {@code currentDocumentId} should be intercepted.
         *
         * @param currentDocumentId active document identifier at paste time
         * @return {@code true} if the snapshot matches a multi-selection in the same document
         */
        public boolean matchesSameProjectMultiSelection(final String currentDocumentId) {
            return selectedIds.size() >= MIN_NATIVE_INTERCEPT_SELECTION
                    && currentDocumentId != null
                    && !currentDocumentId.isEmpty()
                    && documentId.equals(currentDocumentId);
        }
    }

    private final PluginContext context;
    private final PluginLocalization i18n;
    private final PluginLogger logger;
    private final Consumer<StatusNotification> notifier;
    private final TargetDialogPrompt targetDialogPrompt;
    private final AtomicBoolean internalOperation = new AtomicBoolean(false);

    /**
     * Creates a paste service using a no-op target dialog prompt.
     *
     * @param context plugin context
     * @param i18n localization bundle
     * @param logger plugin logger
     * @param notifier status notification consumer
     */
    public InPlacePasteService(
            final PluginContext context,
            final PluginLocalization i18n,
            final PluginLogger logger,
            final Consumer<StatusNotification> notifier) {
        this(context, i18n, logger, notifier, (model, loc, uiRes, candidates, options) -> List.of());
    }

    /**
     * Creates a paste service with a custom target dialog prompt.
     *
     * @param context plugin context
     * @param i18n localization bundle
     * @param logger plugin logger
     * @param notifier status notification consumer
     * @param targetDialogPrompt target selection dialog callback
     */
    public InPlacePasteService(
            final PluginContext context,
            final PluginLocalization i18n,
            final PluginLogger logger,
            final Consumer<StatusNotification> notifier,
            final TargetDialogPrompt targetDialogPrompt) {
        this.context = Objects.requireNonNull(context, "context");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.notifier = Objects.requireNonNull(notifier, "notifier");
        this.targetDialogPrompt = Objects.requireNonNull(targetDialogPrompt, "targetDialogPrompt");
    }

    /**
     * Executes the action for one context-menu selection; safe to call on the UI thread.
     *
     * @param selection context-menu selection to duplicate in place
     */
    public void run(final ContextMenuSelection selection) {
        Objects.requireNonNull(selection, "selection");
        if (selection.items().isEmpty()) {
            notify("WARNING", i18n.text("status.noSelection"));
            return;
        }
        if (context.cubism().activeModel().isEmpty()) {
            notify("WARNING", i18n.text("status.noModel"));
            return;
        }
        final Optional<String> activeDocumentId = activeDocumentId();
        if (activeDocumentId.isEmpty()) {
            notify("WARNING", i18n.text("status.noModel"));
            return;
        }
        final String documentId = activeDocumentId.get();
        final List<String> selectedIds =
                selection.items().stream().map(ContextMenuSelection.Item::id).toList();
        EditorCommandService commands = null;
        boolean pasted = false;
        boolean applied = false;
        HistorySnapshot historyBefore = null;
        internalOperation.set(true);
        try {
            final PaletteTree before = readPalette();
            final InPlacePlacementPlanner.Outcome validation = InPlacePlacementPlanner.resolve(before, selectedIds);
            if (validation instanceof InPlacePlacementPlanner.Rejected rejected) {
                notify("WARNING", rejectionMessage(rejected, false));
                return;
            }
            final List<PaletteTree.Node> resolvedSources = ((InPlacePlacementPlanner.Resolved) validation).sources();
            if (!editorSelectionMatchesSources(before, resolvedSources)) {
                logger.warn(
                        "Paste in Place refused: the editor selection no longer matches the context-menu selection.");
                notify("WARNING", i18n.text("status.selectionChanged"));
                return;
            }
            final Map<String, Optional<DeformerId>> sourceDeformers = readParentDeformers(resolvedSources);
            historyBefore = captureHistorySnapshot();

            commands = context.services().require(EditorCommandService.class);
            requireExecuted(commands.execute(EditorCommand.COPY), "status.copyFailed");
            requireExecuted(commands.execute(EditorCommand.PASTE), "status.pasteFailed");
            pasted = true;

            final PaletteTree after = readPalette();
            final InPlacePlacementPlanner.Outcome outcome = InPlacePlacementPlanner.plan(before, selectedIds, after);
            if (outcome instanceof InPlacePlacementPlanner.Rejected rejected) {
                final boolean reverted = rollbackPaste(commands);
                notify("WARNING", rejectionMessage(rejected, reverted));
                return;
            }
            final InPlacePlacementPlanner.Planned planned = (InPlacePlacementPlanner.Planned) outcome;
            if (planned.plan().pairs().isEmpty()) {
                notify("WARNING", i18n.text("status.noCopies"));
                return;
            }
            final List<DeformerAssignment> deformerAssignments =
                    computeDeformerAssignments(planned.plan().pairs(), sourceDeformers);
            final List<PaletteTree.TransientDeformer> newTransientDeformers = after.newTransientDeformersSince(before);
            applied = true;
            if (!planned.plan().isEmpty() || !deformerAssignments.isEmpty() || !newTransientDeformers.isEmpty()) {
                apply(planned.plan(), deformerAssignments, newTransientDeformers, after);
            }
            if (!planned.warnings().isEmpty()) {
                logger.info("Paste in Place renamed copies: " + String.join("; ", planned.warnings()));
            }
            mergeHistory(historyBefore, PASTE_IN_PLACE_TRANSACTION_LABEL);
            notify("INFO", i18n.format("status.done", planned.plan().pairs().size()));
        } catch (final RuntimeException failure) {
            if (pasted && !applied) {
                rollbackPaste(commands);
            } else if (applied) {
                mergeHistory(historyBefore, PASTE_IN_PLACE_TRANSACTION_LABEL);
            }
            logger.warn("Paste in Place failed: " + failure);
            notify("ERROR", i18n.format("status.failed", failure.getMessage()));
        } finally {
            internalOperation.set(false);
        }
    }

    /**
     * Opens the Paste to Targets dialog for {@code selection} and executes confirmed mappings.
     *
     * @param selection context-menu selection to duplicate to chosen targets
     */
    public void openPasteToTargets(final ContextMenuSelection selection) {
        Objects.requireNonNull(selection, "selection");
        if (selection.items().isEmpty()) {
            notify("WARNING", i18n.text("status.noSelection"));
            return;
        }
        if (context.cubism().activeModel().isEmpty() || activeDocumentId().isEmpty()) {
            notify("WARNING", i18n.text("status.noModel"));
            return;
        }
        final List<String> selectedIds =
                selection.items().stream().map(ContextMenuSelection.Item::id).toList();
        try {
            final CubismModel model = context.cubism().model().active();
            final PaletteTree before = PaletteTree.fromModel(model);
            final InPlacePlacementPlanner.Outcome validation = InPlacePlacementPlanner.resolve(before, selectedIds);
            if (validation instanceof InPlacePlacementPlanner.Rejected rejected) {
                notify("WARNING", rejectionMessage(rejected, false));
                return;
            }
            final List<PaletteTree.Node> sources = ((InPlacePlacementPlanner.Resolved) validation).sources();
            final List<TargetMatcher.TargetOption> partOptions = TargetMatcher.buildTargetOptions(before);
            final List<TargetMatcher.TargetOption> deformerOptions = TargetMatcher.buildDeformerOptions(model);
            final Map<String, TargetMatcher.TargetOption> partById = new HashMap<>(partOptions.size());
            for (final TargetMatcher.TargetOption option : partOptions) {
                partById.put(option.targetId(), option);
            }
            final Map<String, TargetMatcher.TargetOption> deformerById = new HashMap<>(deformerOptions.size());
            for (final TargetMatcher.TargetOption option : deformerOptions) {
                deformerById.put(option.targetId(), option);
            }
            final boolean preferDeformerParent = selection.location() == ContextMenuRegistry.Location.DEFORMER_TAB;
            final Map<String, Optional<DeformerId>> sourceDeformers =
                    preferDeformerParent ? readParentDeformers(sources) : Map.of();
            final TargetMatcher.TargetOption rootOption =
                    new TargetMatcher.TargetOption(PaletteTree.SYNTHETIC_ROOT_ID, "", i18n.text("dialog.targetRoot"));
            final Set<String> reservedIds = new LinkedHashSet<>(before.ids());
            final Set<String> reservedNames = new LinkedHashSet<>();
            for (final String existingId : before.ids()) {
                before.node(existingId).ifPresent(node -> reservedNames.add(node.name()));
            }
            final UiResourceService uiResources =
                    context.services().find(UiResourceService.class).orElse(UiResourceService.unavailable());
            final Set<String> selectedIdSet = new LinkedHashSet<>(sources.size());
            for (final PaletteTree.Node source : sources) {
                selectedIdSet.add(source.id());
            }
            final List<TargetDialogPrompt.TargetCandidate> candidates = new java.util.ArrayList<>(sources.size());
            for (final PaletteTree.Node source : sources) {
                final TargetMatcher.TargetOption defaultPartParent =
                        partById.getOrDefault(source.parentId(), rootOption);
                final TargetMatcher.TargetOption sourceParent;
                final List<TargetMatcher.TargetOption> matchPool;
                final Optional<DeformerId> parentDeformer = sourceDeformers.getOrDefault(source.id(), Optional.empty());
                final boolean internalDeformerChild = preferDeformerParent
                        && parentDeformer.isPresent()
                        && selectedIdSet.contains(parentDeformer.get().value());
                if (preferDeformerParent
                        && parentDeformer.isPresent()
                        && deformerById.containsKey(parentDeformer.get().value())) {
                    sourceParent = deformerById.get(parentDeformer.get().value());
                    matchPool = deformerOptions;
                } else {
                    sourceParent = defaultPartParent;
                    matchPool = partOptions;
                }
                // Preserve internal parent-child deformer relationships by keeping internal children
                // anchored to their cloned parent instead of auto-retargeting them elsewhere.
                final TargetMatcher.TargetOption matchedParent = internalDeformerChild
                        ? sourceParent
                        : TargetMatcher.matchParentAutomatically(sourceParent, matchPool);
                final String initialCopyName = TargetMatcher.resolveInitialCopyName(source.name(), reservedNames);
                final String initialCopyId = TargetMatcher.resolveInitialCopyId(source.id(), reservedIds);
                candidates.add(new TargetDialogPrompt.TargetCandidate(
                        source.id(),
                        source.name(),
                        source.kind(),
                        sourceParent,
                        matchedParent,
                        initialCopyName,
                        initialCopyId));
            }
            final List<TargetMatcher.TargetOption> allOptions =
                    new java.util.ArrayList<>(partOptions.size() + deformerOptions.size() + 1);
            if (candidates.stream()
                    .anyMatch(row -> row.sourceParent().targetId().equals(PaletteTree.SYNTHETIC_ROOT_ID))) {
                allOptions.add(rootOption);
            }
            if (preferDeformerParent) {
                allOptions.addAll(deformerOptions);
                allOptions.addAll(partOptions);
            } else {
                allOptions.addAll(partOptions);
                allOptions.addAll(deformerOptions);
            }
            final List<TargetDialogPrompt.ConfirmedTarget> confirmed =
                    targetDialogPrompt.prompt(model, i18n, uiResources, candidates, allOptions);
            if (confirmed == null || confirmed.isEmpty()) {
                return;
            }
            executeTargetedPaste(confirmed);
        } catch (final RuntimeException failure) {
            logger.warn("Paste to Targets failed: " + failure);
            notify("ERROR", i18n.format("status.failed", failure.getMessage()));
        }
    }

    private void executeTargetedPaste(final List<TargetDialogPrompt.ConfirmedTarget> confirmedRows) {
        final List<String> selectedIds = confirmedRows.stream()
                .map(TargetDialogPrompt.ConfirmedTarget::sourceId)
                .toList();
        final Map<String, TargetDialogPrompt.ConfirmedTarget> rowBySource = new HashMap<>(confirmedRows.size());
        for (final TargetDialogPrompt.ConfirmedTarget row : confirmedRows) {
            rowBySource.put(row.sourceId(), row);
        }
        EditorCommandService commands = null;
        boolean pasted = false;
        boolean applied = false;
        HistorySnapshot historyBefore = null;
        internalOperation.set(true);
        try {
            final PaletteTree before = readPalette();
            final InPlacePlacementPlanner.Outcome validation = InPlacePlacementPlanner.resolve(before, selectedIds);
            if (validation instanceof InPlacePlacementPlanner.Rejected rejected) {
                notify("WARNING", rejectionMessage(rejected, false));
                return;
            }
            final List<PaletteTree.Node> resolvedSources = ((InPlacePlacementPlanner.Resolved) validation).sources();
            if (!editorSelectionMatchesSources(before, resolvedSources)) {
                logger.warn("Paste to Targets refused: the editor selection no longer matches the dialog sources.");
                notify("WARNING", i18n.text("status.selectionChanged"));
                return;
            }
            final Map<String, Optional<DeformerId>> sourceDeformers = readParentDeformers(resolvedSources);
            historyBefore = captureHistorySnapshot();

            commands = context.services().require(EditorCommandService.class);
            requireExecuted(commands.execute(EditorCommand.COPY), "status.copyFailed");
            requireExecuted(commands.execute(EditorCommand.PASTE), "status.pasteFailed");
            pasted = true;

            final PaletteTree after = readPalette();
            final InPlacePlacementPlanner.Outcome outcome = InPlacePlacementPlanner.plan(before, selectedIds, after);
            if (outcome instanceof InPlacePlacementPlanner.Rejected rejected) {
                final boolean reverted = rollbackPaste(commands);
                notify("WARNING", rejectionMessage(rejected, reverted));
                return;
            }
            final InPlacePlacementPlanner.Planned planned = (InPlacePlacementPlanner.Planned) outcome;
            if (planned.plan().pairs().isEmpty()) {
                notify("WARNING", i18n.text("status.noCopies"));
                return;
            }

            final Map<String, PlacementPlan.Move> defaultMoves = new HashMap<>();
            for (final PlacementPlan.Move move : planned.plan().moves()) {
                defaultMoves.put(move.objectId(), move);
            }
            final Map<String, String> copyIdBySourceId =
                    buildCopyIdBySourceId(planned.plan().pairs());
            final List<PlacementPlan.Move> targetMoves = new java.util.ArrayList<>();
            final List<PlacementPlan.Pair> inheritDeformerPairs = new java.util.ArrayList<>();
            final List<DeformerAssignment> explicitDeformerAssignments = new java.util.ArrayList<>();
            for (final PlacementPlan.Pair pair : planned.plan().pairs()) {
                final TargetDialogPrompt.ConfirmedTarget row = rowBySource.get(pair.sourceId());
                final Optional<PaletteTree.Node> sourceNode = before.node(pair.sourceId());
                if (row == null || sourceNode.isEmpty()) {
                    continue;
                }
                final String desiredParent = row.targetParentId();
                final boolean targetIsDeformer = row.targetKind() == EditObjectKind.WARP_DEFORMER
                        || row.targetKind() == EditObjectKind.ROTATION_DEFORMER;
                if (targetIsDeformer) {
                    final PlacementPlan.Move inPlaceMove = defaultMoves.get(pair.copyId());
                    if (inPlaceMove != null) {
                        targetMoves.add(inPlaceMove);
                    }
                    final Optional<DeformerId> resolvedDeformer =
                            resolveTargetDeformer(Optional.of(new DeformerId(desiredParent)), copyIdBySourceId);
                    explicitDeformerAssignments.add(
                            new DeformerAssignment(pair.copyId(), pair.kind(), resolvedDeformer));
                } else if (desiredParent.equals(sourceNode.get().parentId())) {
                    final PlacementPlan.Move inPlaceMove = defaultMoves.get(pair.copyId());
                    if (inPlaceMove != null) {
                        targetMoves.add(inPlaceMove);
                    }
                    inheritDeformerPairs.add(pair);
                } else if (!desiredParent.isEmpty() && !PaletteTree.SYNTHETIC_ROOT_ID.equals(desiredParent)) {
                    targetMoves.add(new PlacementPlan.Move(pair.copyId(), desiredParent, 0));
                    inheritDeformerPairs.add(pair);
                }
            }
            final List<DeformerAssignment> deformerAssignments = new java.util.ArrayList<>(
                    computeDeformerAssignments(inheritDeformerPairs, sourceDeformers, copyIdBySourceId));
            deformerAssignments.addAll(explicitDeformerAssignments);
            final List<PaletteTree.TransientDeformer> newTransientDeformers = after.newTransientDeformersSince(before);
            applied = true;
            applyTargeted(
                    targetMoves,
                    deformerAssignments,
                    newTransientDeformers,
                    planned.plan().pairs(),
                    rowBySource,
                    after);
            mergeHistory(historyBefore, PASTE_TO_TARGETS_TRANSACTION_LABEL);
            notify("INFO", i18n.format("status.done", planned.plan().pairs().size()));
        } catch (final RuntimeException failure) {
            if (pasted && !applied) {
                rollbackPaste(commands);
            } else if (applied) {
                mergeHistory(historyBefore, PASTE_TO_TARGETS_TRANSACTION_LABEL);
            }
            logger.warn("Paste to Targets execution failed: " + failure);
            notify("ERROR", i18n.format("status.failed", failure.getMessage()));
        } finally {
            internalOperation.set(false);
        }
    }

    private void applyTargeted(
            final List<PlacementPlan.Move> moves,
            final List<DeformerAssignment> deformerAssignments,
            final List<PaletteTree.TransientDeformer> transientDeformers,
            final List<PlacementPlan.Pair> pairs,
            final Map<String, TargetDialogPrompt.ConfirmedTarget> rowBySource,
            final PaletteTree after) {
        final boolean hasRenamesOrIds = pairs.stream().anyMatch(pair -> {
            final TargetDialogPrompt.ConfirmedTarget row = rowBySource.get(pair.sourceId());
            return row != null
                    && (!row.customName().isEmpty() || !row.customId().isEmpty());
        });
        if (moves.isEmpty() && deformerAssignments.isEmpty() && transientDeformers.isEmpty() && !hasRenamesOrIds) {
            return;
        }
        try {
            runInTransaction(PASTE_TO_TARGETS_TRANSACTION_LABEL, () -> {
                final ModelObjectService objects = context.modelObjects();
                final CubismModel model = context.cubism().model().active();
                for (final PlacementPlan.Move move : moves) {
                    try {
                        objects.reparent(
                                reference(after, move.objectId()), reference(after, move.parentId()), move.index());
                        logger.info("Paste to Targets reparented copy="
                                + move.objectId()
                                + " parent="
                                + move.parentId()
                                + " index="
                                + move.index());
                    } catch (final RuntimeException failure) {
                        if (!isReparentApplied(move)) {
                            throw failure;
                        }
                        logger.warn("Paste to Targets reparent succeeded with unverified history for copy="
                                + move.objectId()
                                + ": "
                                + failure.getMessage());
                    }
                }
                for (final DeformerAssignment assignment : deformerAssignments) {
                    final Optional<DeformerId> currentDeformer =
                            readParentDeformer(model, assignment.copyId(), assignment.kind());
                    if (assignment.targetDeformer().equals(currentDeformer)) {
                        continue;
                    }
                    try {
                        applyDeformerAssignment(model, assignment);
                        logger.info("Paste to Targets set deformer for copy="
                                + assignment.copyId()
                                + " -> "
                                + assignment
                                        .targetDeformer()
                                        .map(DeformerId::value)
                                        .orElse("root"));
                    } catch (final RuntimeException failure) {
                        final Optional<DeformerId> afterDeformer =
                                readParentDeformer(model, assignment.copyId(), assignment.kind());
                        if (!assignment.targetDeformer().equals(afterDeformer)) {
                            throw failure;
                        }
                        logger.warn("Paste to Targets setTargetDeformer succeeded with unverified history for copy="
                                + assignment.copyId()
                                + ": "
                                + failure.getMessage());
                    }
                }
                for (final PlacementPlan.Pair pair : pairs) {
                    final TargetDialogPrompt.ConfirmedTarget row = rowBySource.get(pair.sourceId());
                    if (row == null) {
                        continue;
                    }
                    final String currentName = readCurrentName(model, pair);
                    if (!row.customName().isEmpty() && !row.customName().equals(currentName)) {
                        try {
                            objects.rename(reference(after, pair.copyId()), row.customName());
                            logger.info("Paste to Targets renamed copy=" + pair.copyId() + " -> " + row.customName());
                        } catch (final RuntimeException failure) {
                            if (!row.customName().equals(readCurrentName(model, pair))) {
                                throw failure;
                            }
                            logger.warn("Paste to Targets rename succeeded with unverified history for copy="
                                    + pair.copyId()
                                    + ": "
                                    + failure.getMessage());
                        }
                    }
                    if (!row.customId().isEmpty() && !row.customId().equals(pair.copyId())) {
                        try {
                            applyCustomId(model, pair, row.customId());
                            logger.info("Paste to Targets updated copy ID=" + pair.copyId() + " -> " + row.customId());
                        } catch (final RuntimeException failure) {
                            if (!isIdApplied(row.customId())) {
                                throw failure;
                            }
                            logger.warn("Paste to Targets setId succeeded with unverified history for copy="
                                    + pair.copyId()
                                    + ": "
                                    + failure.getMessage());
                        }
                    }
                }
            });
        } finally {
            // Native DELETE opens its own Cubism edit session, so run it after the transaction closes.
            deleteTransientDeformers(context.modelObjects(), transientDeformers);
        }
    }

    private boolean isReparentApplied(final PlacementPlan.Move move) {
        try {
            final PaletteTree live = readPalette();
            return live.node(move.objectId())
                    .map(node -> move.parentId().equals(node.parentId()))
                    .orElse(false);
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    private boolean isIdApplied(final String customId) {
        try {
            return readPalette().node(customId).isPresent();
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    private static String readCurrentName(final CubismModel model, final PlacementPlan.Pair pair) {
        return switch (pair.kind()) {
            case ART_MESH ->
                model.drawables().find(new ArtMeshId(pair.copyId())).name();
            case WARP_DEFORMER ->
                model.warpDeformers().find(new DeformerId(pair.copyId())).name();
            case ROTATION_DEFORMER ->
                model.rotationDeformers().find(new DeformerId(pair.copyId())).name();
            case PART -> model.parts().find(new PartId(pair.copyId())).name();
            case ART_PATH -> model.artPaths().find(new ArtPathId(pair.copyId())).name();
            case GLUE -> "";
        };
    }

    private static void applyCustomId(final CubismModel model, final PlacementPlan.Pair pair, final String customId) {
        switch (pair.kind()) {
            case ART_MESH ->
                model.drawables().find(new ArtMeshId(pair.copyId())).setId(customId);
            case WARP_DEFORMER ->
                model.warpDeformers().find(new DeformerId(pair.copyId())).setId(new DeformerId(customId));
            case ROTATION_DEFORMER ->
                model.rotationDeformers().find(new DeformerId(pair.copyId())).setId(new DeformerId(customId));
            case PART -> model.parts().find(new PartId(pair.copyId())).setId(new PartId(customId));
            case ART_PATH -> model.artPaths().find(new ArtPathId(pair.copyId())).setId(new ArtPathId(customId));
            case GLUE -> {}
        }
    }

    /**
     * Returns whether this service is currently executing its own programmatic copy/paste.
     *
     * @return {@code true} while an internal operation is active
     */
    public boolean isInternalOperation() {
        return internalOperation.get();
    }

    /**
     * Captures a multi-selection copy snapshot right before native Cubism Copy runs.
     *
     * <p>Returns empty for single-object selections, unsupported selections, or unavailable models
     * so native Cubism behavior passes through untouched.
     *
     * @return captured copy snapshot, or empty when native copy should pass through
     */
    public Optional<CopySnapshot> captureNativeCopy() {
        if (context.cubism().activeModel().isEmpty()) {
            return Optional.empty();
        }
        final Optional<String> activeDocumentId = activeDocumentId();
        if (activeDocumentId.isEmpty()) {
            return Optional.empty();
        }
        try {
            final SelectionSummary summary = context.selectionQuery().currentSelection();
            final List<String> selectedIds = summary.selectedModelObjectIds().stream()
                    .map(ModelObjectId::value)
                    .distinct()
                    .toList();
            if (selectedIds.size() < MIN_NATIVE_INTERCEPT_SELECTION) {
                return Optional.empty();
            }
            final PaletteTree before = readPalette();
            final InPlacePlacementPlanner.Outcome validation = InPlacePlacementPlanner.resolve(before, selectedIds);
            if (!(validation instanceof InPlacePlacementPlanner.Resolved resolved)) {
                return Optional.empty();
            }
            final Map<String, Optional<DeformerId>> sourceDeformers = readParentDeformers(resolved.sources());
            logger.info("Paste in Place captured native copy: count=" + selectedIds.size() + " doc="
                    + activeDocumentId.get());
            return Optional.of(new CopySnapshot(activeDocumentId.get(), selectedIds, sourceDeformers));
        } catch (final dev.turboism.sdk.cubism.CubismServiceException | RuntimeException failure) {
            logger.warn("Paste in Place skipped native copy capture: " + failure.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Captures the pre-paste palette when native Paste targets the same document as {@code snapshot}.
     *
     * <p>Returns empty for single-object snapshots, cross-project pastes, or missing sources so
     * native Cubism paste passes through untouched.
     *
     * @param snapshot previously captured copy snapshot
     * @return pre-paste palette snapshot, or empty when native paste should pass through
     */
    public Optional<PaletteTree> captureBeforeNativePaste(final CopySnapshot snapshot) {
        if (snapshot == null || context.cubism().activeModel().isEmpty()) {
            return Optional.empty();
        }
        final Optional<String> activeDocumentId = activeDocumentId();
        if (activeDocumentId.isEmpty() || !snapshot.matchesSameProjectMultiSelection(activeDocumentId.get())) {
            return Optional.empty();
        }
        try {
            final PaletteTree beforePaste = readPalette();
            final InPlacePlacementPlanner.Outcome validation =
                    InPlacePlacementPlanner.resolve(beforePaste, snapshot.selectedIds());
            if (!(validation instanceof InPlacePlacementPlanner.Resolved)) {
                return Optional.empty();
            }
            return Optional.of(beforePaste);
        } catch (final RuntimeException failure) {
            logger.warn("Paste in Place skipped native paste capture: " + failure.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Repositions newly pasted multi-selection copies once Cubism commits the native paste.
     *
     * @param snapshot captured copy snapshot
     * @param beforePaste palette tree captured immediately before paste
     * @param beforeHistory history snapshot captured before paste
     * @return {@code true} when new palette objects were observed and handled; {@code false} when
     *     native paste has not committed any new palette objects yet
     */
    public boolean tryFinishNativePaste(
            final CopySnapshot snapshot, final PaletteTree beforePaste, final HistorySnapshot beforeHistory) {
        if (snapshot == null || beforePaste == null) {
            return true;
        }
        final Optional<String> activeDocumentId = activeDocumentId();
        if (activeDocumentId.isEmpty() || !snapshot.matchesSameProjectMultiSelection(activeDocumentId.get())) {
            return true;
        }
        internalOperation.set(true);
        try {
            final PaletteTree afterPaste = readPalette();
            final Set<String> newIds = new LinkedHashSet<>(afterPaste.ids());
            newIds.removeAll(beforePaste.ids());
            if (newIds.isEmpty()) {
                return false;
            }
            final InPlacePlacementPlanner.Outcome outcome =
                    InPlacePlacementPlanner.plan(beforePaste, snapshot.selectedIds(), afterPaste);
            if (outcome instanceof InPlacePlacementPlanner.Rejected rejected) {
                logger.warn("Paste in Place left native paste untouched: " + rejected.code() + " " + rejected.detail());
                return true;
            }
            final InPlacePlacementPlanner.Planned planned = (InPlacePlacementPlanner.Planned) outcome;
            if (planned.plan().pairs().isEmpty()) {
                return true;
            }
            final List<DeformerAssignment> deformerAssignments =
                    computeDeformerAssignments(planned.plan().pairs(), snapshot.sourceDeformers());
            final List<PaletteTree.TransientDeformer> newTransientDeformers =
                    afterPaste.newTransientDeformersSince(beforePaste);
            if (!planned.plan().isEmpty() || !deformerAssignments.isEmpty() || !newTransientDeformers.isEmpty()) {
                apply(planned.plan(), deformerAssignments, newTransientDeformers, afterPaste);
            }
            logger.info("Paste in Place repositioned native paste: pairs="
                    + planned.plan().pairs().size()
                    + " moves="
                    + planned.plan().moves().size()
                    + " deformers="
                    + deformerAssignments.size());
            if (!planned.warnings().isEmpty()) {
                logger.info("Paste in Place renamed copies: " + String.join("; ", planned.warnings()));
            }
            mergeHistory(beforeHistory, PASTE_IN_PLACE_TRANSACTION_LABEL);
            notify("INFO", i18n.format("status.done", planned.plan().pairs().size()));
            return true;
        } catch (final RuntimeException failure) {
            mergeHistory(beforeHistory, PASTE_IN_PLACE_TRANSACTION_LABEL);
            logger.warn("Paste in Place failed after native paste: " + failure);
            notify("ERROR", i18n.format("status.failed", failure.getMessage()));
            return true;
        } finally {
            internalOperation.set(false);
        }
    }

    /**
     * Returns the identifier of the currently active document.
     *
     * @return active document identifier, or empty when unavailable
     */
    public Optional<String> activeDocumentId() {
        return context.cubism()
                .activeDocument()
                .map(document -> document.documentId())
                .filter(id -> !id.isBlank());
    }

    /**
     * Target deformer assignment to apply to a pasted copy.
     *
     * @param copyId pasted copy identifier
     * @param kind object kind of the copy
     * @param targetDeformer desired parent deformer, or empty for root
     */
    public record DeformerAssignment(String copyId, EditObjectKind kind, Optional<DeformerId> targetDeformer) {}

    /**
     * Reads the current palette tree from the active model.
     *
     * @return current palette tree snapshot
     */
    public PaletteTree readPalette() {
        return PaletteTree.fromModel(context.cubism().model().active());
    }

    /**
     * Captures the native Undo history before a paste batch; unavailable history fails open.
     *
     * @return captured history snapshot
     */
    public HistorySnapshot captureHistorySnapshot() {
        try {
            final HistorySnapshot snapshot = context.cubism().history().snapshot();
            return snapshot == null ? HistorySnapshot.unavailable() : snapshot;
        } catch (RuntimeException failure) {
            return HistorySnapshot.unavailable();
        }
    }

    /** Collapses the native paste and placement entries into one Undo group when possible. */
    private void mergeHistory(final HistorySnapshot before, final String label) {
        if (before == null || before.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return;
        }
        try {
            if (context.cubism().history().mergeEntriesSince(before, label)) {
                logger.info("Paste in Place grouped Undo history entries into: " + label);
            } else {
                logger.warn("Paste in Place could not group Undo history entries recorded since position "
                        + before.position());
            }
        } catch (RuntimeException failure) {
            logger.warn("Paste in Place skipped Undo history grouping: " + failure.getMessage());
        }
    }

    /** Captures each source's parent deformer before paste so copies can return to the same deformer. */
    private Map<String, Optional<DeformerId>> readParentDeformers(final List<PaletteTree.Node> sources) {
        final Map<String, Optional<DeformerId>> parents = new HashMap<>();
        try {
            final CubismModel model = context.cubism().model().active();
            for (final PaletteTree.Node source : sources) {
                final Optional<DeformerId> parentDeformer = readParentDeformer(model, source.id(), source.kind());
                if (parentDeformer != null) {
                    parents.put(source.id(), parentDeformer);
                }
            }
        } catch (final RuntimeException failure) {
            logger.warn("Paste in Place skipped deformer-parent capture: " + failure.getMessage());
        }
        return parents;
    }

    private List<DeformerAssignment> computeDeformerAssignments(
            final List<PlacementPlan.Pair> pairs, final Map<String, Optional<DeformerId>> sourceDeformers) {
        return computeDeformerAssignments(pairs, sourceDeformers, buildCopyIdBySourceId(pairs));
    }

    private List<DeformerAssignment> computeDeformerAssignments(
            final List<PlacementPlan.Pair> pairs,
            final Map<String, Optional<DeformerId>> sourceDeformers,
            final Map<String, String> copyIdBySourceId) {
        if (sourceDeformers.isEmpty()) {
            return List.of();
        }
        try {
            final CubismModel model = context.cubism().model().active();
            final java.util.ArrayList<DeformerAssignment> assignments = new java.util.ArrayList<>();
            for (final PlacementPlan.Pair pair : pairs) {
                if (!sourceDeformers.containsKey(pair.sourceId())) {
                    continue;
                }
                final Optional<DeformerId> desired =
                        resolveTargetDeformer(sourceDeformers.get(pair.sourceId()), copyIdBySourceId);
                final Optional<DeformerId> current = readParentDeformer(model, pair.copyId(), pair.kind());
                if (current != null && !current.equals(desired)) {
                    assignments.add(new DeformerAssignment(pair.copyId(), pair.kind(), desired));
                }
            }
            return assignments;
        } catch (final RuntimeException failure) {
            logger.warn("Paste in Place skipped deformer-parent diff: " + failure.getMessage());
            return List.of();
        }
    }

    /**
     * Maps a source deformer parent to its cloned counterpart when the parent was copied together.
     *
     * @param sourceParent original parent deformer identifier
     * @param copyIdBySourceId mapping from source object IDs to pasted copy IDs
     * @return resolved target deformer identifier
     */
    public static Optional<DeformerId> resolveTargetDeformer(
            final Optional<DeformerId> sourceParent, final Map<String, String> copyIdBySourceId) {
        if (sourceParent == null || sourceParent.isEmpty()) {
            return Optional.empty();
        }
        final String clonedParentId = copyIdBySourceId.get(sourceParent.get().value());
        if (clonedParentId != null && !clonedParentId.isEmpty()) {
            return Optional.of(new DeformerId(clonedParentId));
        }
        return sourceParent;
    }

    /**
     * Builds a lookup map from source object ID to pasted copy ID.
     *
     * @param pairs matched source-to-copy pairs
     * @return map from source ID to copy ID
     */
    public static Map<String, String> buildCopyIdBySourceId(final List<PlacementPlan.Pair> pairs) {
        final Map<String, String> map = new HashMap<>(pairs.size());
        for (final PlacementPlan.Pair pair : pairs) {
            map.put(pair.sourceId(), pair.copyId());
        }
        return map;
    }

    private static Optional<DeformerId> readParentDeformer(
            final CubismModel model, final String id, final EditObjectKind kind) {
        return InPlacePasteModelOps.readParentDeformer(model, id, kind);
    }

    /**
     * Applies planned reparent moves, deformer assignments, and transient deformer cleanup.
     *
     * @param plan computed placement plan
     * @param deformerAssignments deformer parent assignments to apply
     * @param transientDeformers transient host deformers to delete after the transaction
     * @param after palette tree after native paste
     */
    public void apply(
            final PlacementPlan plan,
            final List<DeformerAssignment> deformerAssignments,
            final List<PaletteTree.TransientDeformer> transientDeformers,
            final PaletteTree after) {
        try {
            runInTransaction(PASTE_IN_PLACE_TRANSACTION_LABEL, () -> {
                final ModelObjectService objects = context.modelObjects();
                final CubismModel model = deformerAssignments.isEmpty()
                        ? null
                        : context.cubism().model().active();
                for (final PlacementPlan.Move move : plan.moves()) {
                    try {
                        objects.reparent(
                                reference(after, move.objectId()), reference(after, move.parentId()), move.index());
                        logger.info("Paste in Place reparented copy="
                                + move.objectId()
                                + " parent="
                                + move.parentId()
                                + " index="
                                + move.index());
                    } catch (final RuntimeException failure) {
                        if (!isReparentApplied(move)) {
                            throw failure;
                        }
                        logger.warn("Paste in Place reparent succeeded with unverified history for copy="
                                + move.objectId()
                                + ": "
                                + failure.getMessage());
                    }
                }
                for (final DeformerAssignment assignment : deformerAssignments) {
                    final Optional<DeformerId> currentDeformer =
                            readParentDeformer(model, assignment.copyId(), assignment.kind());
                    if (assignment.targetDeformer().equals(currentDeformer)) {
                        continue;
                    }
                    try {
                        applyDeformerAssignment(model, assignment);
                        logger.info("Paste in Place set deformer for copy="
                                + assignment.copyId()
                                + " -> "
                                + assignment
                                        .targetDeformer()
                                        .map(DeformerId::value)
                                        .orElse("root"));
                    } catch (final RuntimeException failure) {
                        final Optional<DeformerId> afterDeformer =
                                readParentDeformer(model, assignment.copyId(), assignment.kind());
                        if (!assignment.targetDeformer().equals(afterDeformer)) {
                            throw failure;
                        }
                        logger.warn("Paste in Place setTargetDeformer succeeded with unverified history for copy="
                                + assignment.copyId()
                                + ": "
                                + failure.getMessage());
                    }
                }
            });
        } finally {
            // Native DELETE opens its own Cubism edit session, so run it after the transaction closes.
            deleteTransientDeformers(context.modelObjects(), transientDeformers);
        }
    }

    private boolean editorSelectionMatchesSources(final PaletteTree before, final List<PaletteTree.Node> sources) {
        return InPlacePasteModelOps.editorSelectionMatchesSources(context, logger, before, sources);
    }

    private void deleteTransientDeformers(
            final ModelObjectService objects, final List<PaletteTree.TransientDeformer> transientDeformers) {
        InPlacePasteModelOps.deleteTransientDeformers(objects, transientDeformers, logger);
    }

    private void runInTransaction(final String label, final Runnable work) {
        InPlacePasteModelOps.runInTransaction(context, label, work);
    }

    private static void applyDeformerAssignment(final CubismModel model, final DeformerAssignment assignment) {
        InPlacePasteModelOps.applyDeformerAssignment(model, assignment);
    }

    private boolean rollbackPaste(final EditorCommandService commands) {
        return InPlacePasteModelOps.rollbackPaste(commands, logger);
    }

    private static ModelObjectReference reference(final PaletteTree after, final String id) {
        return InPlacePasteModelOps.reference(after, id);
    }

    private void requireExecuted(final EditorCommandResult result, final String failureKey) {
        if (!result.executed()) {
            throw new IllegalStateException(i18n.text(failureKey) + " (" + result.status() + ")");
        }
    }

    private String rejectionMessage(final InPlacePlacementPlanner.Rejected rejected, final boolean reverted) {
        return switch (rejected.code()) {
            case "empty-selection", "unknown-selection" -> i18n.text("status.noSelection");
            case "nested-selection" -> i18n.text("status.nested");
            case "unsupported-kind", "root-selection" -> i18n.format("status.unsupported", rejected.detail());
            case "copy-count", "copy-kind", "detached-copy", "missing-source", "root-parent" ->
                i18n.text(reverted ? "status.mismatchReverted" : "status.mismatch");
            default -> i18n.format("status.failed", rejected.detail());
        };
    }

    private void notify(final String severity, final String message) {
        notifier.accept(new StatusNotification(STATUS_ID, severity, message));
    }

    /**
     * Builds the notifier the plugin wires to the host UI capability service.
     *
     * @param context plugin context
     * @return status notification consumer
     */
    public static Consumer<StatusNotification> hostNotifier(final PluginContext context) {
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

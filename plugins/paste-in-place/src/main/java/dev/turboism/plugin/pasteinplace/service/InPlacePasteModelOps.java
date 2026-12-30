package dev.turboism.plugin.pasteinplace.service;

import dev.turboism.plugin.pasteinplace.model.InPlacePlacementPlanner;
import dev.turboism.plugin.pasteinplace.model.PaletteTree;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.edit.EditObjectKind;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Package-private model and cleanup helpers shared by {@link InPlacePasteService}. */
final class InPlacePasteModelOps {

    private InPlacePasteModelOps() {}

    static boolean editorSelectionMatchesSources(
            final PluginContext context,
            final PluginLogger logger,
            final PaletteTree before,
            final List<PaletteTree.Node> sources) {
        final SelectionQueryService selectionQuery;
        try {
            selectionQuery = context.selectionQuery();
        } catch (RuntimeException failure) {
            return true;
        }
        if (selectionQuery == null || !selectionQuery.isAvailable()) {
            return true;
        }
        final List<String> currentIds;
        try {
            currentIds = selectionQuery.currentSelection().selectedModelObjectIds().stream()
                    .map(ModelObjectId::value)
                    .filter(id -> before.node(id).isPresent())
                    .distinct()
                    .toList();
        } catch (dev.turboism.sdk.cubism.CubismServiceException | RuntimeException failure) {
            logger.warn("Paste in Place skipped selection verification: " + failure.getMessage());
            return true;
        }
        if (currentIds.isEmpty()) {
            return false;
        }
        final InPlacePlacementPlanner.Outcome actual = InPlacePlacementPlanner.resolve(before, currentIds);
        if (!(actual instanceof InPlacePlacementPlanner.Resolved resolved)) {
            return false;
        }
        final Set<String> expectedIds = new LinkedHashSet<>();
        for (final PaletteTree.Node source : sources) {
            expectedIds.add(source.id());
        }
        final Set<String> actualIds = new LinkedHashSet<>();
        for (final PaletteTree.Node source : resolved.sources()) {
            actualIds.add(source.id());
        }
        return expectedIds.equals(actualIds);
    }

    static void runInTransaction(final PluginContext context, final String label, final Runnable work) {
        final AuthoringTransactionService transactions = context.cubism().authoringTransactions();
        if (transactions == null) {
            work.run();
            return;
        }
        final RuntimeException[] innerFailure = new RuntimeException[1];
        final AuthoringTransactionResult<Boolean> result =
                transactions.execute(AuthoringTransactionOptions.of(label), () -> {
                    try {
                        work.run();
                        return Boolean.TRUE;
                    } catch (final RuntimeException failure) {
                        innerFailure[0] = failure;
                        throw failure;
                    }
                });
        if (result.outcome() == AuthoringTransactionOutcome.UNAVAILABLE) {
            work.run();
            return;
        }
        if (result.outcome() == AuthoringTransactionOutcome.COMMITTED
                || result.outcome() == AuthoringTransactionOutcome.NO_CHANGE) {
            return;
        }
        if (innerFailure[0] != null) {
            throw innerFailure[0];
        }
        throw new IllegalStateException("Authoring transaction failed ("
                + result.outcome()
                + "): "
                + result.diagnosticId().orElse("unknown"));
    }

    static Optional<DeformerId> readParentDeformer(
            final CubismModel model, final String id, final EditObjectKind kind) {
        return switch (kind) {
            case ART_MESH -> model.drawables().find(new ArtMeshId(id)).parentDeformerId();
            case WARP_DEFORMER -> model.warpDeformers().find(new DeformerId(id)).parentDeformerId();
            case ROTATION_DEFORMER ->
                model.rotationDeformers().find(new DeformerId(id)).parentDeformerId();
            case PART, ART_PATH, GLUE -> null;
        };
    }

    static void applyDeformerAssignment(
            final CubismModel model, final InPlacePasteService.DeformerAssignment assignment) {
        switch (assignment.kind()) {
            case ART_MESH -> {
                final Drawable drawable = model.drawables().find(new ArtMeshId(assignment.copyId()));
                drawable.setTargetDeformer(assignment.targetDeformer());
            }
            case WARP_DEFORMER -> {
                final Deformer deformer = model.warpDeformers().find(new DeformerId(assignment.copyId()));
                deformer.setTargetDeformer(assignment.targetDeformer());
            }
            case ROTATION_DEFORMER -> {
                final Deformer deformer = model.rotationDeformers().find(new DeformerId(assignment.copyId()));
                deformer.setTargetDeformer(assignment.targetDeformer());
            }
            case PART, ART_PATH, GLUE -> {}
        }
    }

    static void deleteTransientDeformers(
            final ModelObjectService objects,
            final List<PaletteTree.TransientDeformer> transientDeformers,
            final PluginLogger logger) {
        for (final PaletteTree.TransientDeformer transientDeformer : transientDeformers) {
            final ModelObjectKind kind = transientDeformer.kind() == EditObjectKind.WARP_DEFORMER
                    ? ModelObjectKind.WARP_DEFORMER
                    : ModelObjectKind.ROTATION_DEFORMER;
            try {
                objects.delete(
                        new ModelObjectReference(kind, transientDeformer.id()),
                        ModelObjectDeletePolicy.REJECT_REFERENCED);
                logger.info("Paste in Place removed transient deformer=" + transientDeformer.id());
            } catch (final RuntimeException failure) {
                logger.warn("Paste in Place could not remove transient deformer="
                        + transientDeformer.id()
                        + ": "
                        + failure.getMessage());
            }
        }
    }

    static boolean rollbackPaste(final EditorCommandService commands, final PluginLogger logger) {
        if (commands == null) {
            return false;
        }
        try {
            final EditorCommandResult result = commands.execute(EditorCommand.UNDO);
            if (!result.executed()) {
                logger.warn("Paste in Place could not undo native paste (" + result.status() + ")");
                return false;
            }
            return true;
        } catch (final RuntimeException failure) {
            logger.warn("Paste in Place rollback failed: " + failure.getMessage());
            return false;
        }
    }

    static ModelObjectReference reference(final PaletteTree after, final String id) {
        final PaletteTree.Node node =
                after.node(id).orElseThrow(() -> new IllegalArgumentException("Palette object is absent: " + id));
        final ModelObjectKind kind = toModelKind(node.kind());
        if (kind == null) {
            throw new IllegalArgumentException("Palette object cannot be repositioned: " + node.name());
        }
        return new ModelObjectReference(kind, id);
    }

    static ModelObjectKind toModelKind(final EditObjectKind kind) {
        return switch (kind) {
            case PART -> ModelObjectKind.PART;
            case ART_MESH -> ModelObjectKind.ART_MESH;
            case WARP_DEFORMER -> ModelObjectKind.WARP_DEFORMER;
            case ROTATION_DEFORMER -> ModelObjectKind.ROTATION_DEFORMER;
            case ART_PATH, GLUE -> null;
        };
    }
}

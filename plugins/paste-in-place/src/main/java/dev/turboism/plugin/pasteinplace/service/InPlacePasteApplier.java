package dev.turboism.plugin.pasteinplace.service;

import dev.turboism.plugin.pasteinplace.model.PaletteTree;
import dev.turboism.plugin.pasteinplace.model.PlacementPlan;
import dev.turboism.plugin.pasteinplace.service.InPlacePasteService.DeformerAssignment;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Applies planned reparent moves, deformer-parent assignments, and transient deformer cleanup
 * inside a host transaction.
 */
final class InPlacePasteApplier {

    private InPlacePasteApplier() {}

    static Map<String, Optional<DeformerId>> readParentDeformers(
            final PluginContext context, final PluginLogger logger, final List<PaletteTree.Node> sources) {
        final Map<String, Optional<DeformerId>> parents = new HashMap<>();
        try {
            final CubismModel model = context.cubism().model().active();
            for (final PaletteTree.Node source : sources) {
                final Optional<DeformerId> parentDeformer =
                        InPlacePasteModelOps.readParentDeformer(model, source.id(), source.kind());
                if (parentDeformer != null) {
                    parents.put(source.id(), parentDeformer);
                }
            }
        } catch (final RuntimeException failure) {
            logger.warn("Paste in Place skipped deformer-parent capture: " + failure.getMessage());
        }
        return parents;
    }

    static List<DeformerAssignment> computeDeformerAssignments(
            final PluginContext context,
            final PluginLogger logger,
            final List<PlacementPlan.Pair> pairs,
            final Map<String, Optional<DeformerId>> sourceDeformers,
            final Map<String, String> copyIdBySourceId) {
        if (sourceDeformers.isEmpty()) {
            return List.of();
        }
        try {
            final CubismModel model = context.cubism().model().active();
            final List<DeformerAssignment> assignments = new ArrayList<>();
            for (final PlacementPlan.Pair pair : pairs) {
                if (!sourceDeformers.containsKey(pair.sourceId())) {
                    continue;
                }
                final Optional<DeformerId> desired = InPlacePasteService.resolveTargetDeformer(
                        sourceDeformers.get(pair.sourceId()), copyIdBySourceId);
                final Optional<DeformerId> current =
                        InPlacePasteModelOps.readParentDeformer(model, pair.copyId(), pair.kind());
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

    static void apply(
            final PluginContext context,
            final PluginLogger logger,
            final String transactionLabel,
            final PlacementPlan plan,
            final List<DeformerAssignment> deformerAssignments,
            final List<PaletteTree.TransientDeformer> transientDeformers,
            final PaletteTree after,
            final Predicate<PlacementPlan.Move> isReparentApplied) {
        try {
            InPlacePasteModelOps.runInTransaction(context, transactionLabel, () -> {
                final ModelObjectService objects = context.modelObjects();
                final CubismModel model = deformerAssignments.isEmpty()
                        ? null
                        : context.cubism().model().active();
                for (final PlacementPlan.Move move : plan.moves()) {
                    try {
                        objects.reparent(
                                InPlacePasteModelOps.reference(after, move.objectId()),
                                InPlacePasteModelOps.reference(after, move.parentId()),
                                move.index());
                        logger.info("Paste in Place reparented copy="
                                + move.objectId()
                                + " parent="
                                + move.parentId()
                                + " index="
                                + move.index());
                    } catch (final RuntimeException failure) {
                        if (!isReparentApplied.test(move)) {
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
                            InPlacePasteModelOps.readParentDeformer(model, assignment.copyId(), assignment.kind());
                    if (assignment.targetDeformer().equals(currentDeformer)) {
                        continue;
                    }
                    try {
                        InPlacePasteModelOps.applyDeformerAssignment(model, assignment);
                        logger.info("Paste in Place set deformer for copy="
                                + assignment.copyId()
                                + " -> "
                                + assignment
                                        .targetDeformer()
                                        .map(DeformerId::value)
                                        .orElse("root"));
                    } catch (final RuntimeException failure) {
                        final Optional<DeformerId> afterDeformer =
                                InPlacePasteModelOps.readParentDeformer(model, assignment.copyId(), assignment.kind());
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
            InPlacePasteModelOps.deleteTransientDeformers(context.modelObjects(), transientDeformers, logger);
        }
    }
}

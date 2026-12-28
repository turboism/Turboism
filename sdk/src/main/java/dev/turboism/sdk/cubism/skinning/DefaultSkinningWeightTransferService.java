package dev.turboism.sdk.cubism.skinning;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferEngine.CleanupComputation;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferEngine.GlueTransferTarget;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferEngine.OrientedGlueData;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferEngine.PlannedCleanupWrite;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferEngine.PlannedGlueWrite;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferEngine.TransferComputation;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Default SDK-contract implementation of {@link SkinningWeightTransferService}.
 *
 * <p>Performs all geometry reads, spatial sampling, and pre-validation before opening a single
 * {@link dev.turboism.sdk.cubism.transaction.AuthoringTransactionService} Undo group.</p>
 */
final class DefaultSkinningWeightTransferService implements SkinningWeightTransferService {

    private static final String TRANSFER_TX_LABEL = "Transfer Skinning Weights";
    private static final String CLEANUP_TX_LABEL = "Cleanup Skinning Weights";

    private final CubismFacade cubism;
    private final CubismModel directModel;

    DefaultSkinningWeightTransferService(final CubismFacade cubism, final CubismModel directModel) {
        this.cubism = cubism;
        this.directModel = directModel;
    }

    @Override
    public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
        Objects.requireNonNull(request, "request");
        final CubismModel model = activeModel();
        return planTransfer(model, request).preview();
    }

    @Override
    public WeightTransferResult applyWeightTransfer(final WeightTransferRequest request) {
        Objects.requireNonNull(request, "request");
        final CubismModel initialModel = activeModel();
        // Pre-validate and compute all bindings before opening any native Undo group
        final TransferComputation plan = planTransfer(initialModel, request);
        final boolean hasWork = plan.writes().stream()
                .anyMatch(w -> w.target().createNew() || w.summary().changedBindings() > 0);
        if (!hasWork) {
            return new WeightTransferResult(plan.preview(), List.of(), List.of(), false);
        }

        return executeInTransaction(TRANSFER_TX_LABEL, () -> {
            final CubismModel txModel = activeModel();
            final Glues glues = Objects.requireNonNull(txModel.glues(), "glues");
            final ArrayList<String> updatedGlueIds = new ArrayList<>();
            final ArrayList<String> createdGlueIds = new ArrayList<>();
            final ArrayList<GlueTransferSummary> finalSummaries =
                    new ArrayList<>(plan.writes().size());
            final ArrayList<String> finalAffectedIds = new ArrayList<>();

            for (final PlannedGlueWrite write : plan.writes()) {
                final GlueTransferTarget target = write.target();
                if (target.createNew()) {
                    final ArtMeshId meshA = target.targetMeshIsDrawableA()
                            ? new ArtMeshId(request.targetArtMeshId())
                            : new ArtMeshId(target.targetPartnerArtMeshId());
                    final ArtMeshId meshB = target.targetMeshIsDrawableA()
                            ? new ArtMeshId(target.targetPartnerArtMeshId())
                            : new ArtMeshId(request.targetArtMeshId());
                    final Glue created = glues.create(target.targetGlueId(), meshA, meshB, write.plannedBindings());
                    final String createdId = created.id().value();
                    createdGlueIds.add(createdId);
                    finalAffectedIds.add(createdId);
                    finalSummaries.add(new GlueTransferSummary(
                            write.summary().sourceGlueId(),
                            createdId,
                            true,
                            write.summary().bindingCountBefore(),
                            write.summary().bindingCountAfter(),
                            write.summary().changedBindings()));
                } else if (write.summary().changedBindings() > 0) {
                    final Glue existing = glues.find(new GlueId(target.targetGlueId()));
                    existing.setVertexBindings(write.plannedBindings());
                    updatedGlueIds.add(target.targetGlueId());
                    finalAffectedIds.add(target.targetGlueId());
                    finalSummaries.add(write.summary());
                } else {
                    finalSummaries.add(write.summary());
                }
            }

            final WeightTransferPreview initial = plan.preview();
            final WeightTransferPreview updatedPreview = new WeightTransferPreview(
                    initial.sourceArtMeshId(),
                    initial.targetArtMeshId(),
                    initial.mode(),
                    initial.geometrySpace(),
                    initial.totalTargetVertices(),
                    initial.matchedVertices(),
                    initial.unmatchedVertices(),
                    initial.unmatchedVertexIndices(),
                    initial.unmatchedIndicesTruncated(),
                    finalAffectedIds,
                    finalSummaries,
                    initial.totalChangedBindings());
            return new WeightTransferResult(updatedPreview, updatedGlueIds, createdGlueIds, true);
        });
    }

    @Override
    public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
        Objects.requireNonNull(request, "request");
        final CubismModel initialModel = activeModel();
        final CleanupComputation plan = planCleanup(initialModel, request);
        if (request.dryRun() || plan.result().affectedGlueIds().isEmpty()) {
            return plan.result();
        }

        return executeInTransaction(CLEANUP_TX_LABEL, () -> {
            final CubismModel txModel = activeModel();
            final Glues glues = Objects.requireNonNull(txModel.glues(), "glues");
            for (final PlannedCleanupWrite write : plan.writes()) {
                if (plan.result().affectedGlueIds().contains(write.glue().glueId())) {
                    final Glue existing = glues.find(new GlueId(write.glue().glueId()));
                    existing.setVertexBindings(write.plannedBindings());
                }
            }
            return plan.result();
        });
    }

    private TransferComputation planTransfer(final CubismModel model, final WeightTransferRequest request) {
        final Drawable sourceDrawable = model.drawables().find(new ArtMeshId(request.sourceArtMeshId()));
        final Drawable targetDrawable = model.drawables().find(new ArtMeshId(request.targetArtMeshId()));
        final ArtMeshGeometry sourceGeometry = readGeometry(sourceDrawable, request.geometrySpace());
        final ArtMeshGeometry targetGeometry = readGeometry(targetDrawable, request.geometrySpace());

        final Glues glues = Objects.requireNonNull(model.glues(), "glues");
        final List<Glue> allGlues = List.copyOf(glues.all());
        final Map<String, Glue> glueById = new LinkedHashMap<>(allGlues.size() * 2);
        final List<OrientedGlueData> sourceGlues = new ArrayList<>();
        final Map<String, List<OrientedGlueData>> targetGluesByPartner = new HashMap<>();

        for (final Glue glue : allGlues) {
            final String glueId = glue.id().value();
            glueById.put(glueId, glue);
            final String meshA = glue.drawableAId().value();
            final String meshB = glue.drawableBId().value();
            if (meshA.equals(request.sourceArtMeshId())) {
                sourceGlues.add(new OrientedGlueData(glueId, true, meshB, glue.vertexBindings()));
            } else if (meshB.equals(request.sourceArtMeshId())) {
                sourceGlues.add(new OrientedGlueData(glueId, false, meshA, glue.vertexBindings()));
            }
            if (meshA.equals(request.targetArtMeshId())) {
                targetGluesByPartner
                        .computeIfAbsent(meshB, k -> new ArrayList<>())
                        .add(new OrientedGlueData(glueId, true, meshB, glue.vertexBindings()));
            } else if (meshB.equals(request.targetArtMeshId())) {
                targetGluesByPartner
                        .computeIfAbsent(meshA, k -> new ArrayList<>())
                        .add(new OrientedGlueData(glueId, false, meshA, glue.vertexBindings()));
            }
        }

        final Map<String, OrientedGlueData> sourceById = new LinkedHashMap<>();
        for (OrientedGlueData sg : sourceGlues) {
            sourceById.put(sg.glueId(), sg);
        }

        final Set<String> targetFilter = new HashSet<>(request.targetGlueIds());
        for (String filterId : targetFilter) {
            final Glue g = glueById.get(filterId);
            if (g == null) {
                throw new IllegalArgumentException("targetGlueIds contains unknown Glue ID: " + filterId);
            }
            if (!g.drawableAId().value().equals(request.targetArtMeshId())
                    && !g.drawableBId().value().equals(request.targetArtMeshId())) {
                throw new IllegalArgumentException("targetGlueIds entry " + filterId
                        + " is not attached to target ArtMesh " + request.targetArtMeshId());
            }
        }

        final List<GlueTransferTarget> targets = new ArrayList<>();
        final Set<String> usedTargetGlues = new HashSet<>();

        if (!request.glueMapping().isEmpty()) {
            for (Map.Entry<String, String> entry : request.glueMapping().entrySet()) {
                final String sourceGlueId = entry.getKey();
                final String targetGlueId = entry.getValue();
                final OrientedGlueData sg = sourceById.get(sourceGlueId);
                if (sg == null) {
                    throw new IllegalArgumentException("glueMapping source Glue ID is not attached to source ArtMesh "
                            + request.sourceArtMeshId() + ": " + sourceGlueId);
                }
                if (!targetFilter.isEmpty() && !targetFilter.contains(targetGlueId)) {
                    continue;
                }
                if (!usedTargetGlues.add(targetGlueId)) {
                    throw new IllegalArgumentException("Duplicate target Glue ID in glueMapping: " + targetGlueId);
                }
                final Glue existingTarget = glueById.get(targetGlueId);
                if (existingTarget == null) {
                    throw new IllegalArgumentException("glueMapping target Glue ID does not exist: " + targetGlueId);
                }
                final boolean targetIsA;
                final String partnerId;
                if (existingTarget.drawableAId().value().equals(request.targetArtMeshId())) {
                    targetIsA = true;
                    partnerId = existingTarget.drawableBId().value();
                } else if (existingTarget.drawableBId().value().equals(request.targetArtMeshId())) {
                    targetIsA = false;
                    partnerId = existingTarget.drawableAId().value();
                } else {
                    throw new IllegalArgumentException("glueMapping target Glue " + targetGlueId
                            + " is not attached to target ArtMesh " + request.targetArtMeshId());
                }
                targets.add(new GlueTransferTarget(
                        sg, targetGlueId, false, targetIsA, partnerId, existingTarget.vertexBindings()));
            }
        } else {
            for (final OrientedGlueData sg : sourceGlues) {
                if (sg.partnerArtMeshId().equals(request.targetArtMeshId())) {
                    continue;
                }
                final List<OrientedGlueData> matchingTargets =
                        targetGluesByPartner.getOrDefault(sg.partnerArtMeshId(), List.of());
                if (!matchingTargets.isEmpty()) {
                    final List<OrientedGlueData> filtered = targetFilter.isEmpty()
                            ? matchingTargets
                            : matchingTargets.stream()
                                    .filter(t -> targetFilter.contains(t.glueId()))
                                    .toList();
                    if (filtered.isEmpty()) {
                        continue;
                    }
                    if (filtered.size() > 1) {
                        throw new IllegalArgumentException("Multiple target Glues connect " + request.targetArtMeshId()
                                + " with partner " + sg.partnerArtMeshId() + "; specify explicit glueMapping");
                    }
                    final OrientedGlueData tg = filtered.get(0);
                    if (!usedTargetGlues.add(tg.glueId())) {
                        throw new IllegalArgumentException("Multiple source Glues map to target Glue " + tg.glueId()
                                + "; specify explicit glueMapping");
                    }
                    targets.add(new GlueTransferTarget(
                            sg, tg.glueId(), false, tg.meshIsDrawableA(), tg.partnerArtMeshId(), tg.bindings()));
                } else if (targetFilter.isEmpty()) {
                    final String plannedName = request.targetArtMeshId() + "_" + sg.glueId();
                    targets.add(new GlueTransferTarget(
                            sg, plannedName, true, sg.meshIsDrawableA(), sg.partnerArtMeshId(), List.of()));
                }
            }
        }

        return SkinningWeightTransferEngine.computeTransfer(
                request.sourceArtMeshId(),
                request.targetArtMeshId(),
                sourceGeometry,
                targetGeometry,
                request.mode(),
                request.geometrySpace(),
                request.tolerance(),
                request.mirrorAxis(),
                request.vertexIndices(),
                targets,
                request.cleanupOptions());
    }

    private CleanupComputation planCleanup(final CubismModel model, final WeightCleanupRequest request) {
        final Drawable drawable = model.drawables().find(new ArtMeshId(request.artMeshId()));
        final int vertexCount = readVertexCount(drawable);
        final Glues glues = Objects.requireNonNull(model.glues(), "glues");
        final List<OrientedGlueData> attached = new ArrayList<>();
        for (final Glue glue : glues.all()) {
            final String meshA = glue.drawableAId().value();
            final String meshB = glue.drawableBId().value();
            if (meshA.equals(request.artMeshId())) {
                attached.add(new OrientedGlueData(glue.id().value(), true, meshB, glue.vertexBindings()));
            } else if (meshB.equals(request.artMeshId())) {
                attached.add(new OrientedGlueData(glue.id().value(), false, meshA, glue.vertexBindings()));
            }
        }
        return SkinningWeightTransferEngine.computeCleanup(
                request.artMeshId(), vertexCount, attached, request.options(), request.dryRun());
    }

    private static int readVertexCount(final Drawable drawable) {
        try {
            return Objects.requireNonNull(drawable.authoringSnapshot().sourceGeometry(), "sourceGeometry")
                    .positions()
                    .size();
        } catch (UnsupportedOperationException fallback) {
            return Objects.requireNonNull(drawable.geometry(), "geometry")
                    .positions()
                    .size();
        }
    }

    private static ArtMeshGeometry readGeometry(final Drawable drawable, final GeometrySpace space) {
        if (space == GeometrySpace.SOURCE) {
            return Objects.requireNonNull(drawable.authoringSnapshot().sourceGeometry(), "sourceGeometry");
        }
        return Objects.requireNonNull(drawable.geometry(), "geometry");
    }

    private CubismModel activeModel() {
        if (directModel != null) {
            return directModel;
        }
        return Objects.requireNonNull(cubism.model().active(), "active model");
    }

    private <T> T executeInTransaction(final String label, final AuthoringTransactionWork<T> work) {
        if (directModel != null) {
            try {
                return work.run();
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new IllegalStateException(label + " failed: " + ex.getMessage(), ex);
            }
        }
        final AuthoringTransactionResult<T> tx =
                cubism.authoringTransactions().execute(AuthoringTransactionOptions.of(label), work);
        if (tx.successful()) {
            return tx.value().orElseThrow(() -> new IllegalStateException(label + " returned no result"));
        }
        final String reason = tx.diagnosticId().orElse(tx.outcome().name());
        throw new IllegalStateException(
                label + " transaction failed (" + tx.outcome().name() + "): " + reason);
    }
}

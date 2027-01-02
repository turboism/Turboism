package dev.turboism.sdk.cubism.skinning;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningSpatialIndex.PointGrid;
import dev.turboism.sdk.cubism.skinning.SkinningSpatialIndex.SampleResult;
import dev.turboism.sdk.cubism.skinning.SkinningSpatialIndex.TriangleGrid;
import dev.turboism.sdk.cubism.skinning.SkinningWeightCleaner.CleanupPlan;
import dev.turboism.sdk.cubism.skinning.SkinningWeightCleaner.PlannedGlueUpdate;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferApplyResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferRequest;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure synchronous spatial weight transfer and cleanup engine backed by lightweight 2D uniform grids.
 */
final class SkinningWeightTransferEngine {

    static final int MAX_SOURCE_VERTICES = 100_000;
    static final int MAX_TARGET_VERTICES = 100_000;
    static final int MAX_SOURCE_TRIANGLES = 200_000;
    static final int MAX_GLUES_PER_REQUEST = 256;
    static final int MAX_UNMATCHED_SAMPLE = 256;

    private SkinningWeightTransferEngine() {}

    static WeightTransferPreview previewTransfer(final CubismModel model, final WeightTransferRequest request) {
        final TransferPlan plan = buildTransferPlan(model, request);
        return new WeightTransferPreview(
                request.sourceArtMeshId(),
                request.targetArtMeshId(),
                request.mode(),
                request.geometrySpace(),
                plan.matchedVertices,
                plan.unmatchedVertices,
                plan.unmatchedSample,
                plan.unmatchedTruncated,
                plan.affectedExistingGlueIds,
                plan.newGlues.size(),
                plan.totalResultBindings,
                plan.changedWeightCount);
    }

    static WeightTransferApplyResult applyTransfer(
            final CubismModel model,
            final AuthoringTransactionService transactions,
            final WeightTransferRequest request) {
        Objects.requireNonNull(transactions, "transactions");
        final TransferPlan plan = buildTransferPlan(model, request);
        final boolean hasChanges = !plan.newGlues.isEmpty() || !plan.updatedExistingGlues.isEmpty();
        if (!hasChanges) {
            return new WeightTransferApplyResult(
                    request.sourceArtMeshId(),
                    request.targetArtMeshId(),
                    request.mode(),
                    request.geometrySpace(),
                    false,
                    plan.matchedVertices,
                    plan.unmatchedVertices,
                    plan.unmatchedSample,
                    plan.unmatchedTruncated,
                    List.of(),
                    List.of(),
                    plan.totalResultBindings,
                    0);
        }

        final AuthoringTransactionResult<List<String>> txResult =
                transactions.execute(AuthoringTransactionOptions.of("Transfer Skinning Weights"), () -> {
                    final Glues glues = model.glues();
                    final ArrayList<String> createdIds = new ArrayList<>(plan.newGlues.size());
                    for (final PlannedGlueUpdate update : plan.updatedExistingGlues) {
                        final Glue glue = glues.find(new GlueId(update.glueId()));
                        glue.setVertexBindings(update.bindings());
                    }
                    for (final PlannedGlueCreation creation : plan.newGlues) {
                        final Glue created =
                                glues.create(creation.name, creation.drawableA, creation.drawableB, creation.bindings);
                        createdIds.add(created.id().value());
                    }
                    return List.copyOf(createdIds);
                });

        if (!txResult.successful()) {
            throw new IllegalStateException("Weight transfer transaction failed ("
                    + txResult.outcome()
                    + "): "
                    + txResult.diagnosticId().orElse("unknown"));
        }

        final List<String> createdIds = txResult.value().orElse(List.of());
        final ArrayList<String> allAffected = new ArrayList<>(plan.affectedExistingGlueIds.size() + createdIds.size());
        allAffected.addAll(plan.affectedExistingGlueIds);
        allAffected.addAll(createdIds);

        return new WeightTransferApplyResult(
                request.sourceArtMeshId(),
                request.targetArtMeshId(),
                request.mode(),
                request.geometrySpace(),
                txResult.changed() || !createdIds.isEmpty() || !plan.updatedExistingGlues.isEmpty(),
                plan.matchedVertices,
                plan.unmatchedVertices,
                plan.unmatchedSample,
                plan.unmatchedTruncated,
                List.copyOf(allAffected),
                createdIds,
                plan.totalResultBindings,
                plan.changedWeightCount);
    }

    static WeightCleanupResult cleanupWeights(
            final CubismModel model,
            final AuthoringTransactionService transactions,
            final WeightCleanupRequest request) {
        final CleanupPlan plan = SkinningWeightCleaner.buildCleanupPlan(model, request);
        if (request.dryRun() || plan.updates().isEmpty()) {
            return new WeightCleanupResult(
                    request.artMeshId(),
                    request.dryRun(),
                    !plan.updates().isEmpty(),
                    plan.processedVertices(),
                    plan.modifiedVertices(),
                    plan.prunedBindingCount(),
                    plan.fallbackVertices(),
                    plan.affectedGlueIds(),
                    plan.totalBindingsBefore(),
                    plan.totalBindingsAfter());
        }

        Objects.requireNonNull(transactions, "transactions");
        final AuthoringTransactionResult<Boolean> txResult =
                transactions.execute(AuthoringTransactionOptions.of("Cleanup Skinning Weights"), () -> {
                    final Glues glues = model.glues();
                    for (final PlannedGlueUpdate update : plan.updates()) {
                        final Glue glue = glues.find(new GlueId(update.glueId()));
                        glue.setVertexBindings(update.bindings());
                    }
                    return Boolean.TRUE;
                });

        if (!txResult.successful()) {
            throw new IllegalStateException("Weight cleanup transaction failed ("
                    + txResult.outcome()
                    + "): "
                    + txResult.diagnosticId().orElse("unknown"));
        }

        return new WeightCleanupResult(
                request.artMeshId(),
                false,
                true,
                plan.processedVertices(),
                plan.modifiedVertices(),
                plan.prunedBindingCount(),
                plan.fallbackVertices(),
                plan.affectedGlueIds(),
                plan.totalBindingsBefore(),
                plan.totalBindingsAfter());
    }

    private static TransferPlan buildTransferPlan(final CubismModel model, final WeightTransferRequest request) {
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final ArtMeshId sourceMeshId = new ArtMeshId(request.sourceArtMeshId());
            final ArtMeshId targetMeshId = new ArtMeshId(request.targetArtMeshId());
            final Drawable sourceDrawable = model.drawables().find(sourceMeshId);
            final Drawable targetDrawable = model.drawables().find(targetMeshId);
            final ArtMeshGeometry sourceGeometry = readGeometry(sourceDrawable, request.geometrySpace());
            final ArtMeshGeometry targetGeometry = readGeometry(targetDrawable, request.geometrySpace());

            final int sourceVertexCount = sourceGeometry.positions().size();
            final int targetVertexCount = targetGeometry.positions().size();
            final int sourceTriangleCount = sourceGeometry.triangleIndices().size() / 3;
            if (sourceVertexCount > MAX_SOURCE_VERTICES) {
                throw new BudgetExceededException(
                        "Source ArtMesh vertex count " + sourceVertexCount + " exceeds limit " + MAX_SOURCE_VERTICES);
            }
            if (targetVertexCount > MAX_TARGET_VERTICES) {
                throw new BudgetExceededException(
                        "Target ArtMesh vertex count " + targetVertexCount + " exceeds limit " + MAX_TARGET_VERTICES);
            }
            if (sourceTriangleCount > MAX_SOURCE_TRIANGLES) {
                throw new BudgetExceededException("Source ArtMesh triangle count "
                        + sourceTriangleCount
                        + " exceeds limit "
                        + MAX_SOURCE_TRIANGLES);
            }

            if (request.mode() == TransferMode.TOPOLOGY) {
                if (sourceVertexCount != targetVertexCount
                        || !sourceGeometry.triangleIndices().equals(targetGeometry.triangleIndices())) {
                    throw new IllegalArgumentException(
                            "TOPOLOGY mode requires identical vertex count and triangle indices between source and target");
                }
            }

            final int[] selectedTargetVertices = resolveTargetVertices(request.vertexIndices(), targetVertexCount);
            final List<Glue> allGlues = model.glues().all();
            if (allGlues.size() > MAX_GLUES_PER_REQUEST) {
                throw new BudgetExceededException(
                        "Model Glue count " + allGlues.size() + " exceeds limit " + MAX_GLUES_PER_REQUEST);
            }

            final List<GlueRoute> routes = resolveGlueRoutes(model, allGlues, request);
            if (routes.isEmpty()) {
                throw new IllegalArgumentException("No matching source-to-target Glue mappings found for transfer");
            }
            if (routes.size() > MAX_GLUES_PER_REQUEST) {
                throw new BudgetExceededException(
                        "Resolved Glue count " + routes.size() + " exceeds limit " + MAX_GLUES_PER_REQUEST);
            }

            // Project source vertex coordinates (apply mirrorAxis if provided).
            final float[] srcX = new float[sourceVertexCount];
            final float[] srcY = new float[sourceVertexCount];
            final boolean mirrored = request.mirrorAxis().isPresent();
            final float mirrorAxis = mirrored ? request.mirrorAxis().get() : 0.0F;
            for (int i = 0; i < sourceVertexCount; i++) {
                final Point2 pt = sourceGeometry.positions().get(i);
                srcX[i] = mirrored ? (2.0F * mirrorAxis - pt.x()) : pt.x();
                srcY[i] = pt.y();
            }

            // Build spatial index according to transfer mode.
            final TriangleGrid triangleGrid = request.mode() == TransferMode.INTERPOLATE
                    ? TriangleGrid.build(srcX, srcY, sourceGeometry.triangleIndices())
                    : null;
            final PointGrid pointGrid =
                    request.mode() == TransferMode.NEAREST ? PointGrid.build(srcX, srcY, request.tolerance()) : null;

            // Pre-index source/target bindings (caching each Glue's bindings at most once per GlueId)
            // and cache partner vertex counts via lightweight geometry().
            final Map<GlueId, List<GlueVertexBinding>> glueBindingsCache = new HashMap<>();
            final Map<ArtMeshId, Integer> vertexCountByMeshId = new HashMap<>();
            vertexCountByMeshId.put(sourceMeshId, sourceVertexCount);
            vertexCountByMeshId.put(targetMeshId, targetVertexCount);

            final List<Map<Integer, VertexWeightSample>> sourceBindingsByRoute = new ArrayList<>(routes.size());
            final List<Map<Integer, GlueVertexBinding>> existingTargetByRoute = new ArrayList<>(routes.size());
            final List<List<GlueVertexBinding>> existingTargetBindingsByRoute = new ArrayList<>(routes.size());
            final List<Integer> partnerVertexCounts = new ArrayList<>(routes.size());
            for (final GlueRoute route : routes) {
                final List<GlueVertexBinding> sourceBindings = readGlueBindings(glueBindingsCache, route.sourceGlue);
                sourceBindingsByRoute.add(indexSourceBindings(sourceBindings, route.sourceOnSideA));
                if (route.targetGlue != null) {
                    final List<GlueVertexBinding> targetBindings =
                            readGlueBindings(glueBindingsCache, route.targetGlue);
                    existingTargetBindingsByRoute.add(targetBindings);
                    existingTargetByRoute.add(indexExistingTargetBindings(targetBindings, route.targetOnSideA));
                } else {
                    existingTargetBindingsByRoute.add(List.of());
                    existingTargetByRoute.add(Map.of());
                }
                final ArtMeshId partnerId = new ArtMeshId(route.targetPartnerArtMeshId);
                final int partnerVertexCount = vertexCountByMeshId.computeIfAbsent(
                        partnerId,
                        id -> model.drawables().find(id).geometry().positions().size());
                partnerVertexCounts.add(partnerVertexCount);
            }

            // Sample target vertices.
            final SampleResult[] samples = new SampleResult[selectedTargetVertices.length];
            int matched = 0;
            int unmatched = 0;
            final ArrayList<Integer> unmatchedSample = new ArrayList<>();
            boolean unmatchedTruncated = false;

            for (int s = 0; s < selectedTargetVertices.length; s++) {
                final int tgtIdx = selectedTargetVertices[s];
                final Point2 tgtPt = targetGeometry.positions().get(tgtIdx);
                final SampleResult sample =
                        switch (request.mode()) {
                            case TOPOLOGY -> SampleResult.single(tgtIdx);
                            case NEAREST -> pointGrid.findNearest(tgtPt.x(), tgtPt.y(), request.tolerance());
                            case INTERPOLATE -> triangleGrid.sample(tgtPt.x(), tgtPt.y());
                        };
                samples[s] = sample;
                if (sample != null) {
                    matched++;
                } else {
                    unmatched++;
                    if (unmatchedSample.size() < MAX_UNMATCHED_SAMPLE) {
                        unmatchedSample.add(tgtIdx);
                    } else {
                        unmatchedTruncated = true;
                    }
                }
            }

            // Assemble transferred bindings per route and per target vertex.
            final Set<Integer> selectedSet = new HashSet<>(selectedTargetVertices.length * 2);
            for (final int idx : selectedTargetVertices) {
                selectedSet.add(idx);
            }

            // Per-route mutable map: targetVertexIndex -> VertexWeightSample
            final List<LinkedHashMap<Integer, VertexWeightSample>> plannedByRoute = new ArrayList<>(routes.size());
            for (int r = 0; r < routes.size(); r++) {
                final LinkedHashMap<Integer, VertexWeightSample> map = new LinkedHashMap<>();
                // Preserve existing bindings on non-selected target vertices.
                if (routes.get(r).targetGlue != null) {
                    final boolean onSideA = routes.get(r).targetOnSideA;
                    for (final GlueVertexBinding existing : existingTargetBindingsByRoute.get(r)) {
                        final int selfIdx = onSideA ? existing.vertexIndexA() : existing.vertexIndexB();
                        if (!selectedSet.contains(selfIdx)) {
                            final int partnerIdx = onSideA ? existing.vertexIndexB() : existing.vertexIndexA();
                            final float selfW = onSideA ? existing.weightA() : existing.weightB();
                            final float partnerW = onSideA ? existing.weightB() : existing.weightA();
                            map.put(selfIdx, new VertexWeightSample(partnerIdx, selfW, partnerW));
                        }
                    }
                }
                plannedByRoute.add(map);
            }

            for (int s = 0; s < selectedTargetVertices.length; s++) {
                final int tgtIdx = selectedTargetVertices[s];
                final SampleResult sample = samples[s];
                if (sample == null) {
                    // Unmatched vertices keep their existing target bindings if any.
                    for (int r = 0; r < routes.size(); r++) {
                        final GlueVertexBinding existing =
                                existingTargetByRoute.get(r).get(tgtIdx);
                        if (existing != null) {
                            final boolean onSideA = routes.get(r).targetOnSideA;
                            final int partnerIdx = onSideA ? existing.vertexIndexB() : existing.vertexIndexA();
                            final float selfW = onSideA ? existing.weightA() : existing.weightB();
                            final float partnerW = onSideA ? existing.weightB() : existing.weightA();
                            plannedByRoute.get(r).put(tgtIdx, new VertexWeightSample(partnerIdx, selfW, partnerW));
                        }
                    }
                    continue;
                }

                for (int r = 0; r < routes.size(); r++) {
                    final Map<Integer, VertexWeightSample> srcMap = sourceBindingsByRoute.get(r);
                    final GlueVertexBinding existingTarget =
                            existingTargetByRoute.get(r).get(tgtIdx);
                    final int partnerMax = partnerVertexCounts.get(r);
                    final VertexWeightSample interpolated =
                            interpolateSample(sample, srcMap, existingTarget, routes.get(r).targetOnSideA, partnerMax);
                    if (interpolated != null) {
                        plannedByRoute.get(r).put(tgtIdx, interpolated);
                    }
                }
            }

            // Optional post-transfer cleanup over selected target vertices.
            if (request.cleanup().isPresent()) {
                SkinningWeightCleaner.applyInMemoryCleanupToTransfer(
                        routes,
                        plannedByRoute,
                        selectedTargetVertices,
                        request.cleanup().get());
            }

            // Convert planned maps back into GlueVertexBinding lists and compute diffs.
            final ArrayList<PlannedGlueUpdate> updates = new ArrayList<>();
            final ArrayList<PlannedGlueCreation> creations = new ArrayList<>();
            final ArrayList<String> affectedExistingGlueIds = new ArrayList<>();
            int totalResultBindings = 0;
            int changedWeightCount = 0;

            for (int r = 0; r < routes.size(); r++) {
                final GlueRoute route = routes.get(r);
                final List<GlueVertexBinding> nextBindings =
                        toSortedBindings(plannedByRoute.get(r), route.targetOnSideA);
                totalResultBindings += nextBindings.size();
                if (route.targetGlue != null) {
                    final List<GlueVertexBinding> prevBindings = existingTargetBindingsByRoute.get(r);
                    final int diffCount = SkinningWeightCleaner.countBindingDifferences(prevBindings, nextBindings);
                    if (diffCount > 0) {
                        updates.add(new PlannedGlueUpdate(route.targetGlue.id().value(), nextBindings));
                        affectedExistingGlueIds.add(route.targetGlue.id().value());
                        changedWeightCount += diffCount;
                    }
                } else if (!nextBindings.isEmpty()) {
                    final ArtMeshId drawableA =
                            route.targetOnSideA ? targetMeshId : new ArtMeshId(route.targetPartnerArtMeshId);
                    final ArtMeshId drawableB =
                            route.targetOnSideA ? new ArtMeshId(route.targetPartnerArtMeshId) : targetMeshId;
                    final String name = request.targetArtMeshId() + "_" + route.targetPartnerArtMeshId + "_Glue";
                    creations.add(new PlannedGlueCreation(name, drawableA, drawableB, nextBindings));
                    changedWeightCount += nextBindings.size();
                }
            }

            affectedExistingGlueIds.sort(String::compareTo);
            return new TransferPlan(
                    matched,
                    unmatched,
                    List.copyOf(unmatchedSample),
                    unmatchedTruncated,
                    List.copyOf(affectedExistingGlueIds),
                    List.copyOf(updates),
                    List.copyOf(creations),
                    totalResultBindings,
                    changedWeightCount);
        }
    }

    private static VertexWeightSample interpolateSample(
            final SampleResult sample,
            final Map<Integer, VertexWeightSample> srcBindings,
            final GlueVertexBinding existingTarget,
            final boolean targetOnSideA,
            final int partnerVertexCount) {
        if (sample.isSingle()) {
            final VertexWeightSample src = srcBindings.get(sample.i0());
            if (src == null) {
                return null;
            }
            final int partnerIdx =
                    resolvePartnerIndex(existingTarget, targetOnSideA, src.partnerVertexIndex, partnerVertexCount);
            if (partnerIdx < 0) {
                return null;
            }
            return new VertexWeightSample(
                    partnerIdx,
                    SkinningWeightCleaner.clamp01(src.selfWeight),
                    SkinningWeightCleaner.clamp01(src.partnerWeight));
        }

        final VertexWeightSample s0 = srcBindings.get(sample.i0());
        final VertexWeightSample s1 = srcBindings.get(sample.i1());
        final VertexWeightSample s2 = srcBindings.get(sample.i2());
        if (s0 == null && s1 == null && s2 == null) {
            return null;
        }

        final float wSelf = (s0 != null ? sample.u() * s0.selfWeight : 0.0F)
                + (s1 != null ? sample.v() * s1.selfWeight : 0.0F)
                + (s2 != null ? sample.w() * s2.selfWeight : 0.0F);
        final float wPartner = (s0 != null ? sample.u() * s0.partnerWeight : 0.0F)
                + (s1 != null ? sample.v() * s1.partnerWeight : 0.0F)
                + (s2 != null ? sample.w() * s2.partnerWeight : 0.0F);

        // Pick partner vertex from the highest-barycentric bound corner if target isn't already bound.
        int fallbackPartner = -1;
        float bestCornerWeight = -1.0F;
        if (s0 != null && sample.u() > bestCornerWeight) {
            bestCornerWeight = sample.u();
            fallbackPartner = s0.partnerVertexIndex;
        }
        if (s1 != null && sample.v() > bestCornerWeight) {
            bestCornerWeight = sample.v();
            fallbackPartner = s1.partnerVertexIndex;
        }
        if (s2 != null && sample.w() > bestCornerWeight) {
            fallbackPartner = s2.partnerVertexIndex;
        }

        final int partnerIdx = resolvePartnerIndex(existingTarget, targetOnSideA, fallbackPartner, partnerVertexCount);
        if (partnerIdx < 0) {
            return null;
        }
        return new VertexWeightSample(
                partnerIdx, SkinningWeightCleaner.clamp01(wSelf), SkinningWeightCleaner.clamp01(wPartner));
    }

    private static int resolvePartnerIndex(
            final GlueVertexBinding existingTarget,
            final boolean targetOnSideA,
            final int sourcePartnerIndex,
            final int partnerVertexCount) {
        if (existingTarget != null) {
            return targetOnSideA ? existingTarget.vertexIndexB() : existingTarget.vertexIndexA();
        }
        if (sourcePartnerIndex >= 0 && sourcePartnerIndex < partnerVertexCount) {
            return sourcePartnerIndex;
        }
        return partnerVertexCount > 0 ? Math.max(0, Math.min(sourcePartnerIndex, partnerVertexCount - 1)) : -1;
    }

    private static List<GlueRoute> resolveGlueRoutes(
            final CubismModel model, final List<Glue> allGlues, final WeightTransferRequest request) {
        final Map<String, Glue> glueById = new LinkedHashMap<>();
        final ArrayList<Glue> sourceGlues = new ArrayList<>();
        final ArrayList<Glue> targetGlues = new ArrayList<>();
        for (final Glue glue : allGlues) {
            glueById.put(glue.id().value(), glue);
            final String aId = glue.drawableAId().value();
            final String bId = glue.drawableBId().value();
            if (request.sourceArtMeshId().equals(aId)
                    || request.sourceArtMeshId().equals(bId)) {
                sourceGlues.add(glue);
            }
            if (request.targetArtMeshId().equals(aId)
                    || request.targetArtMeshId().equals(bId)) {
                targetGlues.add(glue);
            }
        }

        final ArrayList<GlueRoute> routes = new ArrayList<>();
        if (!request.glueMapping().isEmpty()) {
            for (final Map.Entry<String, String> entry : request.glueMapping().entrySet()) {
                final Glue srcGlue = glueById.get(entry.getKey());
                final Glue dstGlue = glueById.get(entry.getValue());
                if (srcGlue == null) {
                    throw new IllegalArgumentException("Source Glue not found: " + entry.getKey());
                }
                if (dstGlue == null) {
                    throw new IllegalArgumentException("Target Glue not found: " + entry.getValue());
                }
                final boolean srcOnA = isMeshOnSideA(srcGlue, request.sourceArtMeshId(), "source");
                final boolean dstOnA = isMeshOnSideA(dstGlue, request.targetArtMeshId(), "target");
                final String dstPartner = dstOnA
                        ? dstGlue.drawableBId().value()
                        : dstGlue.drawableAId().value();
                routes.add(new GlueRoute(srcGlue, srcOnA, dstGlue, dstOnA, dstPartner));
            }
            return routes;
        }

        final List<Glue> candidateTargets;
        if (!request.targetGlueIds().isEmpty()) {
            final ArrayList<Glue> filtered =
                    new ArrayList<>(request.targetGlueIds().size());
            for (final String dstId : request.targetGlueIds()) {
                final Glue dstGlue = glueById.get(dstId);
                if (dstGlue == null) {
                    throw new IllegalArgumentException("Target Glue not found: " + dstId);
                }
                isMeshOnSideA(dstGlue, request.targetArtMeshId(), "target");
                filtered.add(dstGlue);
            }
            candidateTargets = filtered;
        } else {
            candidateTargets = targetGlues;
        }

        final Map<String, Glue> targetByPartner = new LinkedHashMap<>();
        for (final Glue dstGlue : candidateTargets) {
            final boolean dstOnA =
                    request.targetArtMeshId().equals(dstGlue.drawableAId().value());
            final String partner = dstOnA
                    ? dstGlue.drawableBId().value()
                    : dstGlue.drawableAId().value();
            targetByPartner.putIfAbsent(partner, dstGlue);
        }

        for (final Glue srcGlue : sourceGlues) {
            final boolean srcOnA =
                    request.sourceArtMeshId().equals(srcGlue.drawableAId().value());
            final String srcPartner = srcOnA
                    ? srcGlue.drawableBId().value()
                    : srcGlue.drawableAId().value();
            Glue matchedTarget = targetByPartner.get(srcPartner);
            if (matchedTarget == null && sourceGlues.size() == 1 && candidateTargets.size() == 1) {
                matchedTarget = candidateTargets.get(0);
            }
            if (matchedTarget != null) {
                final boolean dstOnA = request.targetArtMeshId()
                        .equals(matchedTarget.drawableAId().value());
                final String dstPartner = dstOnA
                        ? matchedTarget.drawableBId().value()
                        : matchedTarget.drawableAId().value();
                routes.add(new GlueRoute(srcGlue, srcOnA, matchedTarget, dstOnA, dstPartner));
            } else if (request.createMissingGlues() && !srcPartner.equals(request.targetArtMeshId())) {
                // Verify partner ArtMesh exists before planning creation.
                model.drawables().find(new ArtMeshId(srcPartner));
                routes.add(new GlueRoute(srcGlue, srcOnA, null, srcOnA, srcPartner));
            }
        }
        return routes;
    }

    private static boolean isMeshOnSideA(final Glue glue, final String meshId, final String role) {
        if (meshId.equals(glue.drawableAId().value())) {
            return true;
        }
        if (meshId.equals(glue.drawableBId().value())) {
            return false;
        }
        throw new IllegalArgumentException(
                "Glue '" + glue.id().value() + "' is not attached to " + role + " ArtMesh '" + meshId + "'");
    }

    private static ArtMeshGeometry readGeometry(final Drawable drawable, final GeometrySpace space) {
        return space == GeometrySpace.SOURCE ? drawable.authoringSnapshot().sourceGeometry() : drawable.geometry();
    }

    private static int[] resolveTargetVertices(final List<Integer> requested, final int vertexCount) {
        if (requested.isEmpty()) {
            final int[] all = new int[vertexCount];
            for (int i = 0; i < vertexCount; i++) {
                all[i] = i;
            }
            return all;
        }
        final int[] result = new int[requested.size()];
        final Set<Integer> seen = new HashSet<>(requested.size() * 2);
        for (int i = 0; i < requested.size(); i++) {
            final int idx = requested.get(i);
            if (idx < 0 || idx >= vertexCount) {
                throw new IllegalArgumentException(
                        "Target vertex index " + idx + " is out of bounds (vertexCount=" + vertexCount + ")");
            }
            if (!seen.add(idx)) {
                throw new IllegalArgumentException("Duplicate target vertex index: " + idx);
            }
            result[i] = idx;
        }
        return result;
    }

    private static List<GlueVertexBinding> readGlueBindings(
            final Map<GlueId, List<GlueVertexBinding>> cache, final Glue glue) {
        return cache.computeIfAbsent(glue.id(), ignored -> List.copyOf(glue.vertexBindings()));
    }

    private static Map<Integer, VertexWeightSample> indexSourceBindings(
            final List<GlueVertexBinding> bindings, final boolean onSideA) {
        final HashMap<Integer, VertexWeightSample> map = new HashMap<>();
        for (final GlueVertexBinding binding : bindings) {
            final int selfIdx = onSideA ? binding.vertexIndexA() : binding.vertexIndexB();
            final int partnerIdx = onSideA ? binding.vertexIndexB() : binding.vertexIndexA();
            final float selfW = onSideA ? binding.weightA() : binding.weightB();
            final float partnerW = onSideA ? binding.weightB() : binding.weightA();
            final VertexWeightSample prev = map.get(selfIdx);
            if (prev == null || selfW > prev.selfWeight) {
                map.put(selfIdx, new VertexWeightSample(partnerIdx, selfW, partnerW));
            }
        }
        return map;
    }

    private static Map<Integer, GlueVertexBinding> indexExistingTargetBindings(
            final List<GlueVertexBinding> bindings, final boolean onSideA) {
        final HashMap<Integer, GlueVertexBinding> map = new HashMap<>();
        for (final GlueVertexBinding binding : bindings) {
            final int selfIdx = onSideA ? binding.vertexIndexA() : binding.vertexIndexB();
            map.putIfAbsent(selfIdx, binding);
        }
        return map;
    }

    private static List<GlueVertexBinding> toSortedBindings(
            final Map<Integer, VertexWeightSample> byVertex, final boolean targetOnSideA) {
        final ArrayList<GlueVertexBinding> list = new ArrayList<>(byVertex.size());
        for (final Map.Entry<Integer, VertexWeightSample> entry : byVertex.entrySet()) {
            final int selfIdx = entry.getKey();
            final VertexWeightSample sample = entry.getValue();
            list.add(
                    targetOnSideA
                            ? new GlueVertexBinding(
                                    selfIdx, sample.partnerVertexIndex, sample.selfWeight, sample.partnerWeight)
                            : new GlueVertexBinding(
                                    sample.partnerVertexIndex, selfIdx, sample.partnerWeight, sample.selfWeight));
        }
        return SkinningWeightCleaner.sortBindings(list);
    }

    record VertexWeightSample(int partnerVertexIndex, float selfWeight, float partnerWeight) {}

    record GlueRoute(
            Glue sourceGlue,
            boolean sourceOnSideA,
            Glue targetGlue,
            boolean targetOnSideA,
            String targetPartnerArtMeshId) {
        String routeKey() {
            return targetGlue != null ? targetGlue.id().value() : "new:" + targetPartnerArtMeshId;
        }
    }

    private record PlannedGlueCreation(
            String name, ArtMeshId drawableA, ArtMeshId drawableB, List<GlueVertexBinding> bindings) {}

    private record TransferPlan(
            int matchedVertices,
            int unmatchedVertices,
            List<Integer> unmatchedSample,
            boolean unmatchedTruncated,
            List<String> affectedExistingGlueIds,
            List<PlannedGlueUpdate> updatedExistingGlues,
            List<PlannedGlueCreation> newGlues,
            int totalResultBindings,
            int changedWeightCount) {}
}

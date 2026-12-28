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
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexWeightsException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupOptions;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferApplyResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferRequest;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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

    private static final float BARYCENTRIC_EPS = 1e-4F;
    private static final float WEIGHT_CHANGE_EPS = 1e-6F;
    private static final double DEGENERATE_AREA_EPS = 1e-12;
    private static final int MAX_GRID_DIM = 64;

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
                        final Glue glue = glues.find(new GlueId(update.glueId));
                        glue.setVertexBindings(update.bindings);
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
        final CleanupPlan plan = buildCleanupPlan(model, request);
        if (request.dryRun() || plan.updates.isEmpty()) {
            return new WeightCleanupResult(
                    request.artMeshId(),
                    request.dryRun(),
                    !plan.updates.isEmpty(),
                    plan.processedVertices,
                    plan.modifiedVertices,
                    plan.prunedBindingCount,
                    plan.fallbackVertices,
                    plan.affectedGlueIds,
                    plan.totalBindingsBefore,
                    plan.totalBindingsAfter);
        }

        Objects.requireNonNull(transactions, "transactions");
        final AuthoringTransactionResult<Boolean> txResult =
                transactions.execute(AuthoringTransactionOptions.of("Cleanup Skinning Weights"), () -> {
                    final Glues glues = model.glues();
                    for (final PlannedGlueUpdate update : plan.updates) {
                        final Glue glue = glues.find(new GlueId(update.glueId));
                        glue.setVertexBindings(update.bindings);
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
                plan.processedVertices,
                plan.modifiedVertices,
                plan.prunedBindingCount,
                plan.fallbackVertices,
                plan.affectedGlueIds,
                plan.totalBindingsBefore,
                plan.totalBindingsAfter);
    }

    private static TransferPlan buildTransferPlan(final CubismModel model, final WeightTransferRequest request) {
        final Drawable sourceDrawable = model.drawables().find(new ArtMeshId(request.sourceArtMeshId()));
        final Drawable targetDrawable = model.drawables().find(new ArtMeshId(request.targetArtMeshId()));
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
            throw new BudgetExceededException(
                    "Source ArtMesh triangle count " + sourceTriangleCount + " exceeds limit " + MAX_SOURCE_TRIANGLES);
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

        // Pre-index source bindings per route by source vertex index.
        final List<Map<Integer, VertexWeightSample>> sourceBindingsByRoute = new ArrayList<>(routes.size());
        final List<Map<Integer, GlueVertexBinding>> existingTargetByRoute = new ArrayList<>(routes.size());
        final List<Integer> partnerVertexCounts = new ArrayList<>(routes.size());
        for (final GlueRoute route : routes) {
            sourceBindingsByRoute.add(indexSourceBindings(route.sourceGlue, route.sourceOnSideA));
            existingTargetByRoute.add(
                    route.targetGlue != null
                            ? indexExistingTargetBindings(route.targetGlue, route.targetOnSideA)
                            : Map.of());
            final Drawable partnerDrawable = model.drawables().find(new ArtMeshId(route.targetPartnerArtMeshId));
            partnerVertexCounts.add(readGeometry(partnerDrawable, request.geometrySpace())
                    .positions()
                    .size());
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
                for (final GlueVertexBinding existing : routes.get(r).targetGlue.vertexBindings()) {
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
            applyInMemoryCleanupToTransfer(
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
            final List<GlueVertexBinding> nextBindings = toSortedBindings(plannedByRoute.get(r), route.targetOnSideA);
            totalResultBindings += nextBindings.size();
            if (route.targetGlue != null) {
                final List<GlueVertexBinding> prevBindings = route.targetGlue.vertexBindings();
                final int diffCount = countBindingDifferences(prevBindings, nextBindings);
                if (diffCount > 0) {
                    updates.add(new PlannedGlueUpdate(route.targetGlue.id().value(), nextBindings));
                    affectedExistingGlueIds.add(route.targetGlue.id().value());
                    changedWeightCount += diffCount;
                }
            } else if (!nextBindings.isEmpty()) {
                final ArtMeshId drawableA = route.targetOnSideA
                        ? new ArtMeshId(request.targetArtMeshId())
                        : new ArtMeshId(route.targetPartnerArtMeshId);
                final ArtMeshId drawableB = route.targetOnSideA
                        ? new ArtMeshId(route.targetPartnerArtMeshId)
                        : new ArtMeshId(request.targetArtMeshId());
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

    private static CleanupPlan buildCleanupPlan(final CubismModel model, final WeightCleanupRequest request) {
        final Drawable targetDrawable = model.drawables().find(new ArtMeshId(request.artMeshId()));
        final int vertexCount = targetDrawable.geometry().positions().size();
        if (vertexCount > MAX_TARGET_VERTICES) {
            throw new BudgetExceededException(
                    "ArtMesh vertex count " + vertexCount + " exceeds limit " + MAX_TARGET_VERTICES);
        }

        final List<Glue> allGlues = model.glues().all();
        if (allGlues.size() > MAX_GLUES_PER_REQUEST) {
            throw new BudgetExceededException(
                    "Model Glue count " + allGlues.size() + " exceeds limit " + MAX_GLUES_PER_REQUEST);
        }

        final ArrayList<MeshGlueRef> meshGlues = new ArrayList<>();
        final HashMap<String, MeshGlueRef> meshGlueById = new HashMap<>();
        int totalBindingsBefore = 0;
        for (final Glue glue : allGlues) {
            final String aId = glue.drawableAId().value();
            final String bId = glue.drawableBId().value();
            if (request.artMeshId().equals(aId) || request.artMeshId().equals(bId)) {
                final boolean onSideA = request.artMeshId().equals(aId);
                final MeshGlueRef ref = new MeshGlueRef(glue, onSideA);
                meshGlues.add(ref);
                meshGlueById.put(glue.id().value(), ref);
                totalBindingsBefore += glue.vertexBindings().size();
            }
        }

        final Set<String> restrictSet = new LinkedHashSet<>(request.restrictToGlueIds());
        for (final String glueId : restrictSet) {
            if (!meshGlueById.containsKey(glueId)) {
                throw new IllegalArgumentException(
                        "Glue '" + glueId + "' is not attached to ArtMesh '" + request.artMeshId() + "'");
            }
        }

        final Set<Integer> selectedVertices;
        if (request.vertexIndices().isEmpty()) {
            selectedVertices = null;
        } else {
            selectedVertices = new LinkedHashSet<>();
            for (final int idx : request.vertexIndices()) {
                if (idx < 0 || idx >= vertexCount) {
                    throw new IllegalArgumentException(
                            "Vertex index " + idx + " is out of bounds for ArtMesh (vertexCount=" + vertexCount + ")");
                }
                if (!selectedVertices.add(idx)) {
                    throw new IllegalArgumentException("Duplicate vertex index in vertexIndices: " + idx);
                }
            }
        }

        // Gather all bindings per vertex across all Glues attached to this ArtMesh.
        final LinkedHashMap<Integer, List<VertexGlueInfluence>> byVertex = new LinkedHashMap<>();
        final LinkedHashMap<String, List<GlueVertexBinding>> untouchedByGlue = new LinkedHashMap<>();
        for (final MeshGlueRef ref : meshGlues) {
            untouchedByGlue.put(ref.glueId(), new ArrayList<>());
            for (final GlueVertexBinding binding : ref.glue.vertexBindings()) {
                final int selfIdx = ref.onSideA ? binding.vertexIndexA() : binding.vertexIndexB();
                final int partnerIdx = ref.onSideA ? binding.vertexIndexB() : binding.vertexIndexA();
                final float selfW = ref.onSideA ? binding.weightA() : binding.weightB();
                final float partnerW = ref.onSideA ? binding.weightB() : binding.weightA();
                if (selectedVertices != null && !selectedVertices.contains(selfIdx)) {
                    untouchedByGlue.get(ref.glueId()).add(binding);
                } else {
                    byVertex.computeIfAbsent(selfIdx, ignored -> new ArrayList<>())
                            .add(new VertexGlueInfluence(ref.glueId(), ref.onSideA, partnerIdx, selfW, partnerW));
                }
            }
        }

        final LinkedHashMap<String, List<GlueVertexBinding>> rebuiltByGlue = new LinkedHashMap<>();
        for (final MeshGlueRef ref : meshGlues) {
            rebuiltByGlue.put(ref.glueId(), new ArrayList<>(untouchedByGlue.get(ref.glueId())));
        }

        int processedVertices = 0;
        int modifiedVertices = 0;
        int prunedBindingCount = 0;
        int fallbackVertices = 0;

        for (final Map.Entry<Integer, List<VertexGlueInfluence>> entry : byVertex.entrySet()) {
            final int vertexIdx = entry.getKey();
            final List<VertexGlueInfluence> original = entry.getValue();
            processedVertices++;

            final PrunedVertexOutcome outcome = pruneAndNormalizeVertex(
                    vertexIdx,
                    original,
                    request.maxInfluences(),
                    request.cutoff(),
                    restrictSet,
                    request.emptyVertexPolicy());

            if (outcome.usedFallback) {
                fallbackVertices++;
            }
            prunedBindingCount += (original.size() - outcome.kept.size());
            if (influencesDiffer(original, outcome.kept)) {
                modifiedVertices++;
            }

            for (final VertexGlueInfluence kept : outcome.kept) {
                final GlueVertexBinding binding = kept.onSideA
                        ? new GlueVertexBinding(vertexIdx, kept.partnerVertexIndex, kept.selfWeight, kept.partnerWeight)
                        : new GlueVertexBinding(
                                kept.partnerVertexIndex, vertexIdx, kept.partnerWeight, kept.selfWeight);
                rebuiltByGlue.get(kept.glueId).add(binding);
            }
        }

        final ArrayList<PlannedGlueUpdate> updates = new ArrayList<>();
        final ArrayList<String> affectedGlueIds = new ArrayList<>();
        int totalBindingsAfter = 0;

        for (final MeshGlueRef ref : meshGlues) {
            final List<GlueVertexBinding> next = sortBindings(rebuiltByGlue.get(ref.glueId()));
            totalBindingsAfter += next.size();
            if (countBindingDifferences(ref.glue.vertexBindings(), next) > 0) {
                updates.add(new PlannedGlueUpdate(ref.glueId(), next));
                affectedGlueIds.add(ref.glueId());
            }
        }

        return new CleanupPlan(
                processedVertices,
                modifiedVertices,
                prunedBindingCount,
                fallbackVertices,
                List.copyOf(affectedGlueIds),
                totalBindingsBefore,
                totalBindingsAfter,
                List.copyOf(updates));
    }

    private static void applyInMemoryCleanupToTransfer(
            final List<GlueRoute> routes,
            final List<LinkedHashMap<Integer, VertexWeightSample>> plannedByRoute,
            final int[] selectedTargetVertices,
            final WeightCleanupOptions options) {
        final Set<String> restrictSet = new LinkedHashSet<>(options.restrictToGlueIds());
        for (final int vertexIdx : selectedTargetVertices) {
            final ArrayList<VertexGlueInfluence> influences = new ArrayList<>();
            final HashMap<String, Integer> routeIndexByKey = new HashMap<>();
            for (int r = 0; r < routes.size(); r++) {
                final VertexWeightSample sample = plannedByRoute.get(r).get(vertexIdx);
                if (sample != null) {
                    final String key = routes.get(r).routeKey();
                    routeIndexByKey.put(key, r);
                    influences.add(new VertexGlueInfluence(
                            key,
                            routes.get(r).targetOnSideA,
                            sample.partnerVertexIndex,
                            sample.selfWeight,
                            sample.partnerWeight));
                }
            }
            if (influences.isEmpty()) {
                continue;
            }
            final PrunedVertexOutcome outcome = pruneAndNormalizeVertex(
                    vertexIdx,
                    influences,
                    options.maxInfluences(),
                    options.cutoff(),
                    restrictSet,
                    options.emptyVertexPolicy());
            // Clear existing route entries for this vertex and re-insert kept ones.
            for (int r = 0; r < routes.size(); r++) {
                plannedByRoute.get(r).remove(vertexIdx);
            }
            for (final VertexGlueInfluence kept : outcome.kept) {
                final int r = routeIndexByKey.get(kept.glueId);
                plannedByRoute
                        .get(r)
                        .put(
                                vertexIdx,
                                new VertexWeightSample(kept.partnerVertexIndex, kept.selfWeight, kept.partnerWeight));
            }
        }
    }

    private static PrunedVertexOutcome pruneAndNormalizeVertex(
            final int vertexIdx,
            final List<VertexGlueInfluence> original,
            final int maxInfluences,
            final float cutoff,
            final Set<String> restrictToGlueIds,
            final EmptyVertexPolicy emptyVertexPolicy) {
        final Comparator<VertexGlueInfluence> deterministicOrder = Comparator.comparingDouble(
                        (VertexGlueInfluence v) -> -v.selfWeight)
                .thenComparing(v -> v.glueId)
                .thenComparingInt(v -> v.partnerVertexIndex);

        final ArrayList<VertexGlueInfluence> allowed = new ArrayList<>(original.size());
        for (final VertexGlueInfluence inf : original) {
            if (restrictToGlueIds.isEmpty() || restrictToGlueIds.contains(inf.glueId)) {
                allowed.add(inf);
            }
        }

        final ArrayList<VertexGlueInfluence> kept = new ArrayList<>(allowed.size());
        for (final VertexGlueInfluence inf : allowed) {
            if (inf.selfWeight >= cutoff && inf.selfWeight > 0.0F) {
                kept.add(inf);
            }
        }

        kept.sort(deterministicOrder);
        if (kept.size() > maxInfluences) {
            kept.subList(maxInfluences, kept.size()).clear();
        }

        boolean usedFallback = false;
        if (kept.isEmpty()) {
            if (emptyVertexPolicy == EmptyVertexPolicy.REJECT) {
                throw new EmptyVertexWeightsException(
                        vertexIdx,
                        "Cleanup removed all valid Glue influences on vertex "
                                + vertexIdx
                                + " (cutoff="
                                + cutoff
                                + ", maxInfluences="
                                + maxInfluences
                                + ")");
            }
            // KEEP_DOMINANT: pick highest-weight from allowed (or original if allowed is empty).
            final List<VertexGlueInfluence> pool = allowed.isEmpty() ? original : allowed;
            final ArrayList<VertexGlueInfluence> sortedPool = new ArrayList<>(pool);
            sortedPool.sort(deterministicOrder);
            final VertexGlueInfluence dominant = sortedPool.get(0);
            kept.add(new VertexGlueInfluence(
                    dominant.glueId, dominant.onSideA, dominant.partnerVertexIndex, 1.0F, 0.0F));
            usedFallback = true;
            return new PrunedVertexOutcome(List.copyOf(kept), usedFallback);
        }

        // Deterministic normalization so kept selfWeights sum to 1.0f.
        double sum = 0.0;
        for (final VertexGlueInfluence inf : kept) {
            sum += inf.selfWeight;
        }
        final ArrayList<VertexGlueInfluence> normalized = new ArrayList<>(kept.size());
        if (sum > 0.0) {
            float running = 0.0F;
            for (int i = 0; i < kept.size(); i++) {
                final VertexGlueInfluence inf = kept.get(i);
                final float normSelf;
                if (i == kept.size() - 1) {
                    normSelf = clamp01(1.0F - running);
                } else {
                    normSelf = clamp01((float) (inf.selfWeight / sum));
                    running += normSelf;
                }
                final float normPartner = clamp01(1.0F - normSelf);
                normalized.add(new VertexGlueInfluence(
                        inf.glueId, inf.onSideA, inf.partnerVertexIndex, normSelf, normPartner));
            }
        } else {
            final VertexGlueInfluence dominant = kept.get(0);
            normalized.add(new VertexGlueInfluence(
                    dominant.glueId, dominant.onSideA, dominant.partnerVertexIndex, 1.0F, 0.0F));
            usedFallback = true;
        }
        return new PrunedVertexOutcome(List.copyOf(normalized), usedFallback);
    }

    private static VertexWeightSample interpolateSample(
            final SampleResult sample,
            final Map<Integer, VertexWeightSample> srcBindings,
            final GlueVertexBinding existingTarget,
            final boolean targetOnSideA,
            final int partnerVertexCount) {
        if (sample.isSingle) {
            final VertexWeightSample src = srcBindings.get(sample.i0);
            if (src == null) {
                return null;
            }
            final int partnerIdx =
                    resolvePartnerIndex(existingTarget, targetOnSideA, src.partnerVertexIndex, partnerVertexCount);
            if (partnerIdx < 0) {
                return null;
            }
            return new VertexWeightSample(partnerIdx, clamp01(src.selfWeight), clamp01(src.partnerWeight));
        }

        final VertexWeightSample s0 = srcBindings.get(sample.i0);
        final VertexWeightSample s1 = srcBindings.get(sample.i1);
        final VertexWeightSample s2 = srcBindings.get(sample.i2);
        if (s0 == null && s1 == null && s2 == null) {
            return null;
        }

        final float wSelf = (s0 != null ? sample.u * s0.selfWeight : 0.0F)
                + (s1 != null ? sample.v * s1.selfWeight : 0.0F)
                + (s2 != null ? sample.w * s2.selfWeight : 0.0F);
        final float wPartner = (s0 != null ? sample.u * s0.partnerWeight : 0.0F)
                + (s1 != null ? sample.v * s1.partnerWeight : 0.0F)
                + (s2 != null ? sample.w * s2.partnerWeight : 0.0F);

        // Pick partner vertex from the highest-barycentric bound corner if target isn't already bound.
        int fallbackPartner = -1;
        float bestCornerWeight = -1.0F;
        if (s0 != null && sample.u > bestCornerWeight) {
            bestCornerWeight = sample.u;
            fallbackPartner = s0.partnerVertexIndex;
        }
        if (s1 != null && sample.v > bestCornerWeight) {
            bestCornerWeight = sample.v;
            fallbackPartner = s1.partnerVertexIndex;
        }
        if (s2 != null && sample.w > bestCornerWeight) {
            fallbackPartner = s2.partnerVertexIndex;
        }

        final int partnerIdx = resolvePartnerIndex(existingTarget, targetOnSideA, fallbackPartner, partnerVertexCount);
        if (partnerIdx < 0) {
            return null;
        }
        return new VertexWeightSample(partnerIdx, clamp01(wSelf), clamp01(wPartner));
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

    private static Map<Integer, VertexWeightSample> indexSourceBindings(final Glue glue, final boolean onSideA) {
        final HashMap<Integer, VertexWeightSample> map = new HashMap<>();
        for (final GlueVertexBinding binding : glue.vertexBindings()) {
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

    private static Map<Integer, GlueVertexBinding> indexExistingTargetBindings(final Glue glue, final boolean onSideA) {
        final HashMap<Integer, GlueVertexBinding> map = new HashMap<>();
        for (final GlueVertexBinding binding : glue.vertexBindings()) {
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
        return sortBindings(list);
    }

    private static List<GlueVertexBinding> sortBindings(final List<GlueVertexBinding> bindings) {
        final ArrayList<GlueVertexBinding> sorted = new ArrayList<>(bindings);
        sorted.sort(Comparator.comparingInt(GlueVertexBinding::vertexIndexA)
                .thenComparingInt(GlueVertexBinding::vertexIndexB));
        // Deduplicate (vertexIndexA, vertexIndexB) pairs deterministically if any collision occurs.
        final LinkedHashMap<Long, GlueVertexBinding> unique = new LinkedHashMap<>(sorted.size() * 2);
        for (final GlueVertexBinding binding : sorted) {
            final long key = (((long) binding.vertexIndexA()) << 32) | (binding.vertexIndexB() & 0xFFFFFFFFL);
            unique.putIfAbsent(key, binding);
        }
        return List.copyOf(unique.values());
    }

    private static int countBindingDifferences(
            final List<GlueVertexBinding> before, final List<GlueVertexBinding> after) {
        final HashMap<Long, GlueVertexBinding> beforeMap = new HashMap<>(before.size() * 2);
        for (final GlueVertexBinding b : before) {
            beforeMap.put((((long) b.vertexIndexA()) << 32) | (b.vertexIndexB() & 0xFFFFFFFFL), b);
        }
        int diffs = 0;
        final HashSet<Long> seen = new HashSet<>(after.size() * 2);
        for (final GlueVertexBinding a : after) {
            final long key = (((long) a.vertexIndexA()) << 32) | (a.vertexIndexB() & 0xFFFFFFFFL);
            seen.add(key);
            final GlueVertexBinding prev = beforeMap.get(key);
            if (prev == null
                    || Math.abs(prev.weightA() - a.weightA()) > WEIGHT_CHANGE_EPS
                    || Math.abs(prev.weightB() - a.weightB()) > WEIGHT_CHANGE_EPS) {
                diffs++;
            }
        }
        for (final Long key : beforeMap.keySet()) {
            if (!seen.contains(key)) {
                diffs++;
            }
        }
        return diffs;
    }

    private static boolean influencesDiffer(
            final List<VertexGlueInfluence> before, final List<VertexGlueInfluence> after) {
        if (before.size() != after.size()) {
            return true;
        }
        final HashMap<String, VertexGlueInfluence> beforeMap = new HashMap<>(before.size() * 2);
        for (final VertexGlueInfluence inf : before) {
            beforeMap.put(inf.glueId + ":" + inf.partnerVertexIndex, inf);
        }
        for (final VertexGlueInfluence inf : after) {
            final VertexGlueInfluence prev = beforeMap.get(inf.glueId + ":" + inf.partnerVertexIndex);
            if (prev == null
                    || Math.abs(prev.selfWeight - inf.selfWeight) > WEIGHT_CHANGE_EPS
                    || Math.abs(prev.partnerWeight - inf.partnerWeight) > WEIGHT_CHANGE_EPS) {
                return true;
            }
        }
        return false;
    }

    private static float clamp01(final float value) {
        if (!Float.isFinite(value) || value <= 0.0F) {
            return 0.0F;
        }
        return Math.min(1.0F, value);
    }

    private record VertexWeightSample(int partnerVertexIndex, float selfWeight, float partnerWeight) {}

    private record VertexGlueInfluence(
            String glueId, boolean onSideA, int partnerVertexIndex, float selfWeight, float partnerWeight) {}

    private record PrunedVertexOutcome(List<VertexGlueInfluence> kept, boolean usedFallback) {}

    private record MeshGlueRef(Glue glue, boolean onSideA) {
        String glueId() {
            return glue.id().value();
        }
    }

    private record GlueRoute(
            Glue sourceGlue,
            boolean sourceOnSideA,
            Glue targetGlue,
            boolean targetOnSideA,
            String targetPartnerArtMeshId) {
        String routeKey() {
            return targetGlue != null ? targetGlue.id().value() : "new:" + targetPartnerArtMeshId;
        }
    }

    private record PlannedGlueUpdate(String glueId, List<GlueVertexBinding> bindings) {}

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

    private record CleanupPlan(
            int processedVertices,
            int modifiedVertices,
            int prunedBindingCount,
            int fallbackVertices,
            List<String> affectedGlueIds,
            int totalBindingsBefore,
            int totalBindingsAfter,
            List<PlannedGlueUpdate> updates) {}

    private record SampleResult(boolean isSingle, int i0, int i1, int i2, float u, float v, float w) {
        static SampleResult single(final int idx) {
            return new SampleResult(true, idx, idx, idx, 1.0F, 0.0F, 0.0F);
        }

        static SampleResult barycentric(
                final int i0, final int i1, final int i2, final float u, final float v, final float w) {
            return new SampleResult(false, i0, i1, i2, u, v, w);
        }
    }

    /** Lightweight 2D Uniform Grid over source mesh triangles for O(1)-average barycentric lookup. */
    private static final class TriangleGrid {
        private final float[] vx;
        private final float[] vy;
        private final int[] triIndices;
        private final float minX;
        private final float minY;
        private final float maxX;
        private final float maxY;
        private final float invCellW;
        private final float invCellH;
        private final int cols;
        private final int rows;
        private final int[][] cells;

        private TriangleGrid(
                final float[] vx,
                final float[] vy,
                final int[] triIndices,
                final float minX,
                final float minY,
                final float maxX,
                final float maxY,
                final float invCellW,
                final float invCellH,
                final int cols,
                final int rows,
                final int[][] cells) {
            this.vx = vx;
            this.vy = vy;
            this.triIndices = triIndices;
            this.minX = minX;
            this.minY = minY;
            this.maxX = maxX;
            this.maxY = maxY;
            this.invCellW = invCellW;
            this.invCellH = invCellH;
            this.cols = cols;
            this.rows = rows;
            this.cells = cells;
        }

        static TriangleGrid build(final float[] vx, final float[] vy, final List<Integer> indices) {
            final int triCount = indices.size() / 3;
            final int[] flat = new int[triCount * 3];
            for (int i = 0; i < flat.length; i++) {
                flat[i] = indices.get(i);
            }
            if (triCount == 0 || vx.length == 0) {
                return new TriangleGrid(vx, vy, flat, 0, 0, 0, 0, 0, 0, 0, 0, new int[0][]);
            }

            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < vx.length; i++) {
                if (vx[i] < minX) minX = vx[i];
                if (vx[i] > maxX) maxX = vx[i];
                if (vy[i] < minY) minY = vy[i];
                if (vy[i] > maxY) maxY = vy[i];
            }

            final int dim = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.ceil(Math.sqrt(triCount))));
            final float width = Math.max(maxX - minX, 1e-6F);
            final float height = Math.max(maxY - minY, 1e-6F);
            final float invCellW = dim / width;
            final float invCellH = dim / height;
            final int cellCount = dim * dim;

            final ArrayList<ArrayList<Integer>> buckets = new ArrayList<>(cellCount);
            for (int i = 0; i < cellCount; i++) {
                buckets.add(null);
            }
            for (int t = 0; t < triCount; t++) {
                final int i0 = flat[t * 3];
                final int i1 = flat[t * 3 + 1];
                final int i2 = flat[t * 3 + 2];
                final float tMinX = Math.min(vx[i0], Math.min(vx[i1], vx[i2]));
                final float tMaxX = Math.max(vx[i0], Math.max(vx[i1], vx[i2]));
                final float tMinY = Math.min(vy[i0], Math.min(vy[i1], vy[i2]));
                final float tMaxY = Math.max(vy[i0], Math.max(vy[i1], vy[i2]));

                final int c0 = clampCell((int) ((tMinX - minX) * invCellW), dim);
                final int c1 = clampCell((int) ((tMaxX - minX) * invCellW), dim);
                final int r0 = clampCell((int) ((tMinY - minY) * invCellH), dim);
                final int r1 = clampCell((int) ((tMaxY - minY) * invCellH), dim);
                for (int r = r0; r <= r1; r++) {
                    for (int c = c0; c <= c1; c++) {
                        final int cellIdx = r * dim + c;
                        ArrayList<Integer> bucket = buckets.get(cellIdx);
                        if (bucket == null) {
                            bucket = new ArrayList<>(4);
                            buckets.set(cellIdx, bucket);
                        }
                        bucket.add(t);
                    }
                }
            }

            final int[][] cells = new int[cellCount][];
            for (int i = 0; i < cellCount; i++) {
                final ArrayList<Integer> bucket = buckets.get(i);
                if (bucket == null) {
                    cells[i] = new int[0];
                } else {
                    final int[] arr = new int[bucket.size()];
                    for (int j = 0; j < arr.length; j++) {
                        arr[j] = bucket.get(j);
                    }
                    cells[i] = arr;
                }
            }
            return new TriangleGrid(vx, vy, flat, minX, minY, maxX, maxY, invCellW, invCellH, dim, dim, cells);
        }

        SampleResult sample(final float px, final float py) {
            if (cols == 0 || rows == 0) {
                return null;
            }
            if (px < minX - BARYCENTRIC_EPS
                    || px > maxX + BARYCENTRIC_EPS
                    || py < minY - BARYCENTRIC_EPS
                    || py > maxY + BARYCENTRIC_EPS) {
                return null;
            }
            final int c = clampCell((int) ((px - minX) * invCellW), cols);
            final int r = clampCell((int) ((py - minY) * invCellH), rows);
            final int[] candidates = cells[r * cols + c];
            for (final int t : candidates) {
                final int i0 = triIndices[t * 3];
                final int i1 = triIndices[t * 3 + 1];
                final int i2 = triIndices[t * 3 + 2];

                final double ax = vx[i0];
                final double ay = vy[i0];
                final double bx = vx[i1];
                final double by = vy[i1];
                final double cx = vx[i2];
                final double cy = vy[i2];

                final double v0x = bx - ax;
                final double v0y = by - ay;
                final double v1x = cx - ax;
                final double v1y = cy - ay;
                final double denom = v0x * v1y - v1x * v0y;
                if (Math.abs(denom) < DEGENERATE_AREA_EPS) {
                    continue;
                }
                final double v2x = px - ax;
                final double v2y = py - ay;
                final double v = (v2x * v1y - v1x * v2y) / denom;
                final double w = (v0x * v2y - v2x * v0y) / denom;
                final double u = 1.0 - v - w;
                if (u >= -BARYCENTRIC_EPS && v >= -BARYCENTRIC_EPS && w >= -BARYCENTRIC_EPS) {
                    final double cu = Math.max(0.0, u);
                    final double cv = Math.max(0.0, v);
                    final double cw = Math.max(0.0, w);
                    final double sum = cu + cv + cw;
                    if (sum > 0.0) {
                        return SampleResult.barycentric(
                                i0, i1, i2, (float) (cu / sum), (float) (cv / sum), (float) (cw / sum));
                    }
                }
            }
            return null;
        }

        private static int clampCell(final int value, final int dim) {
            return Math.max(0, Math.min(dim - 1, value));
        }
    }

    /** Lightweight 2D Uniform Grid over source vertices for bounded nearest-neighbor search. */
    private static final class PointGrid {
        private final float[] vx;
        private final float[] vy;
        private final float minX;
        private final float minY;
        private final float invCellW;
        private final float invCellH;
        private final int cols;
        private final int rows;
        private final int[][] cells;

        private PointGrid(
                final float[] vx,
                final float[] vy,
                final float minX,
                final float minY,
                final float invCellW,
                final float invCellH,
                final int cols,
                final int rows,
                final int[][] cells) {
            this.vx = vx;
            this.vy = vy;
            this.minX = minX;
            this.minY = minY;
            this.invCellW = invCellW;
            this.invCellH = invCellH;
            this.cols = cols;
            this.rows = rows;
            this.cells = cells;
        }

        static PointGrid build(final float[] vx, final float[] vy, final float tolerance) {
            if (vx.length == 0) {
                return new PointGrid(vx, vy, 0, 0, 0, 0, 0, 0, new int[0][]);
            }
            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < vx.length; i++) {
                if (vx[i] < minX) minX = vx[i];
                if (vx[i] > maxX) maxX = vx[i];
                if (vy[i] < minY) minY = vy[i];
                if (vy[i] > maxY) maxY = vy[i];
            }

            final int baseDim = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.ceil(Math.sqrt(vx.length))));
            final float width = Math.max(maxX - minX, 1e-6F);
            final float height = Math.max(maxY - minY, 1e-6F);
            final float cellW = Math.max(width / baseDim, tolerance > 0.0F ? tolerance : width / baseDim);
            final float cellH = Math.max(height / baseDim, tolerance > 0.0F ? tolerance : height / baseDim);
            final int cols = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.ceil(width / cellW)));
            final int rows = Math.max(1, Math.min(MAX_GRID_DIM, (int) Math.ceil(height / cellH)));
            final float invCellW = cols / width;
            final float invCellH = rows / height;
            final int cellCount = cols * rows;

            final ArrayList<ArrayList<Integer>> buckets = new ArrayList<>(cellCount);
            for (int i = 0; i < cellCount; i++) {
                buckets.add(null);
            }
            for (int i = 0; i < vx.length; i++) {
                final int c = Math.max(0, Math.min(cols - 1, (int) ((vx[i] - minX) * invCellW)));
                final int r = Math.max(0, Math.min(rows - 1, (int) ((vy[i] - minY) * invCellH)));
                final int cellIdx = r * cols + c;
                ArrayList<Integer> bucket = buckets.get(cellIdx);
                if (bucket == null) {
                    bucket = new ArrayList<>(4);
                    buckets.set(cellIdx, bucket);
                }
                bucket.add(i);
            }

            final int[][] cells = new int[cellCount][];
            for (int i = 0; i < cellCount; i++) {
                final ArrayList<Integer> bucket = buckets.get(i);
                if (bucket == null) {
                    cells[i] = new int[0];
                } else {
                    final int[] arr = new int[bucket.size()];
                    for (int j = 0; j < arr.length; j++) {
                        arr[j] = bucket.get(j);
                    }
                    cells[i] = arr;
                }
            }
            return new PointGrid(vx, vy, minX, minY, invCellW, invCellH, cols, rows, cells);
        }

        SampleResult findNearest(final float px, final float py, final float tolerance) {
            if (cols == 0 || rows == 0) {
                return null;
            }
            final double maxDistSq = (double) tolerance * (double) tolerance;
            final int cMin = Math.max(0, Math.min(cols - 1, (int) Math.floor((px - tolerance - minX) * invCellW)));
            final int cMax = Math.max(0, Math.min(cols - 1, (int) Math.floor((px + tolerance - minX) * invCellW)));
            final int rMin = Math.max(0, Math.min(rows - 1, (int) Math.floor((py - tolerance - minY) * invCellH)));
            final int rMax = Math.max(0, Math.min(rows - 1, (int) Math.floor((py + tolerance - minY) * invCellH)));

            int bestIdx = -1;
            double bestDistSq = Double.POSITIVE_INFINITY;
            for (int r = rMin; r <= rMax; r++) {
                for (int c = cMin; c <= cMax; c++) {
                    for (final int idx : cells[r * cols + c]) {
                        final double dx = vx[idx] - px;
                        final double dy = vy[idx] - py;
                        final double distSq = dx * dx + dy * dy;
                        if (distSq <= maxDistSq && (distSq < bestDistSq || (distSq == bestDistSq && idx < bestIdx))) {
                            bestDistSq = distSq;
                            bestIdx = idx;
                        }
                    }
                }
            }
            return bestIdx >= 0 ? SampleResult.single(bestIdx) : null;
        }
    }
}
